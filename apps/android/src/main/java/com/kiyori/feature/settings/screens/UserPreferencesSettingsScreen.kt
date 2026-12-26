package com.kiyori.feature.settings.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.UserProfileDocumentRepository
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriGlassCardEdge
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.ui.components.settings.workspace.AssistantSections
import com.kiyori.ui.components.settings.workspace.AssistantStatusPill
import com.kiyori.feature.settings.components.rememberMarkdownSyntaxOutputTransformation
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.common.displays.MarkdownTextComposable
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriScrollStateHandle
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.KiyoriTopBarActionPill
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Suppress("DEPRECATION")
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UserPreferencesSettingsScreen(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val isCurrentScreen = LocalIsCurrentScreen.current
    val settingsColors = LocalKiyoriSettingsColors.current
    val repository = remember(context) { UserProfileDocumentRepository.getInstance(context) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    // State-based input commits a touch selection before focus-driven scrolling. The value-based
    // field can instead bring the stale cursor at the document start back into view.
    val draftEditorState = rememberTextFieldState()
    val editorScrollState = rememberScrollState()
    val markdownSyntaxOutputTransformation = rememberMarkdownSyntaxOutputTransformation()
    var savedMarkdown by remember { mutableStateOf("") }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var loadFailed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var archiveMarkdown by remember { mutableStateOf<String?>(null) }
    var archiveSheetMarkdown by remember { mutableStateOf<String?>(null) }

    val draftMarkdown = draftEditorState.text.toString()
    val hasUnsavedChanges = draftMarkdown != savedMarkdown
    val exceedsLimit = draftMarkdown.length > UserProfileDocumentRepository.MAX_CONTENT_CHARS

    LaunchedEffect(repository, attempt) {
        loading = true
        loadFailed = false
        try {
            val loadedMarkdown = repository.load()
            savedMarkdown = loadedMarkdown
            draftEditorState.edit {
                replace(0, length, loadedMarkdown)
                selection = TextRange(0)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            loadFailed = true
            return@LaunchedEffect
        } finally {
            loading = false
        }
        // An archive read failure must not reset a successfully loaded editor.
        try {
            archiveMarkdown = repository.readLegacyArchive()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            snackbarHostState.showSnackbar(localizedResources.getString(R.string.kiyori_settings_operation_failed))
        }
    }

    fun navigateBackSafely() {
        if (saving) return
        if (hasUnsavedChanges) showDiscardDialog = true else onNavigateBack()
    }

    // AppContent keeps the previous route composed during its exit animation. Once this page is no
    // longer current, its unsaved-change guard must not consume the next settings Back event.
    BackHandler(
        enabled = isCurrentScreen,
        onBack = ::navigateBackSafely,
    )

    fun saveDocument() {
        if (saving || loading || loadFailed || !hasUnsavedChanges || exceedsLimit) return
        saving = true
        scope.launch {
            val notice = try {
                repository.save(draftMarkdown)
                savedMarkdown = draftMarkdown
                R.string.save_successful
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                R.string.save_failed
            } finally {
                saving = false
            }
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(localizedResources.getString(notice))
        }
    }

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.kiyori_ai_settings_user_profile),
        onBack = ::navigateBackSafely,
        snackbarHostState = snackbarHostState,
        headerActionWidth = 136.dp,
        headerAction = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val canSave = !loading && !loadFailed && hasUnsavedChanges && !exceedsLimit && !saving
                KiyoriTopBarActionPill(
                    label = stringResource(R.string.save_action),
                    icon = Icons.Outlined.Save,
                    enabled = canSave,
                    busy = saving,
                    emphasized = canSave,
                    onClick = ::saveDocument,
                )
                Box {
                    KiyoriTopBarIconButton(enabled = !saving && !loading && !loadFailed, onClick = { showMoreMenu = true }) {
                        Icon(
                            imageVector = Icons.Outlined.MoreVert,
                            contentDescription = stringResource(R.string.more)
                        )
                    }
                    DropdownMenu(
                        expanded = showMoreMenu,
                        onDismissRequest = { showMoreMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.copy_content)) },
                            leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                            enabled = draftMarkdown.isNotBlank(),
                            onClick = {
                                showMoreMenu = false
                                context.copyPlainTextToClipboard("user.md", draftMarkdown)
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        localizedResources.getString(R.string.copied_to_clipboard)
                                    )
                                }
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.user_md_reset)) },
                            leadingIcon = { Icon(Icons.Outlined.Restore, contentDescription = null) },
                            onClick = {
                                showMoreMenu = false
                                showResetDialog = true
                            }
                        )
                        archiveMarkdown?.let { archive ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.user_md_legacy_archive)) },
                                leadingIcon = { Icon(Icons.Outlined.Archive, contentDescription = null) },
                                onClick = {
                                    showMoreMenu = false
                                    archiveSheetMarkdown = archive
                                }
                            )
                        }
                    }
                }
            }
        },
    ) { paddingValues ->
        val previewScrollState = rememberScrollState()
        Box(
            modifier =
                Modifier.fillMaxSize()
                    .padding(paddingValues)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Column(
                modifier =
                    Modifier.align(Alignment.TopCenter)
                        .fillMaxHeight()
                        .widthIn(max = 840.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AssistantSections(
                    titles = listOf(
                        stringResource(R.string.user_md_edit_tab),
                        stringResource(R.string.user_md_preview_tab),
                    ),
                    selected = selectedTab,
                ) { selectedTab = it }
                if (!loading && !loadFailed) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            AssistantStatusPill(
                                text = if (hasUnsavedChanges) stringResource(R.string.workspace_unsaved) else "user.md",
                                tone = if (hasUnsavedChanges) KiyoriSemanticTone.ORANGE else KiyoriSemanticTone.BLUE,
                                showDot = hasUnsavedChanges,
                            )
                            Text(
                                text = "${draftMarkdown.length} / ${UserProfileDocumentRepository.MAX_CONTENT_CHARS}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (exceedsLimit) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (exceedsLimit) MaterialTheme.colorScheme.error else settingsColors.secondaryText,
                            )
                        }
                        LinearProgressIndicator(
                            progress = {
                                (draftMarkdown.length.toFloat() / UserProfileDocumentRepository.MAX_CONTENT_CHARS)
                                    .coerceIn(0f, 1f)
                            },
                            strokeCap = StrokeCap.Round,
                            color = if (exceedsLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.fillMaxWidth().height(4.dp),
                        )
                        if (draftMarkdown.isBlank() || selectedTab == 1) {
                            Text(
                                stringResource(R.string.user_md_description),
                                style = MaterialTheme.typography.bodySmall,
                                color = settingsColors.secondaryText,
                            )
                        }
                    }
                }

                // 空文档时提供一键插入推荐结构模板，遵循设置页统一卡片视觉与 48dp 最小触控高度
                if (!loading && !saving && !loadFailed && draftMarkdown.isBlank()) {
                    Surface(
                        onClick = {
                            draftEditorState.edit {
                                replace(0, length, UserProfileDocumentRepository.DEFAULT_TEMPLATE)
                                selection = TextRange(UserProfileDocumentRepository.DEFAULT_TEMPLATE.length)
                            }
                            selectedTab = 0
                        },
                        shape = KiyoriUiShapes.groupCard,
                        color = kiyoriMistBackdropColors().cardFill,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .kiyoriGlassCardEdge(cornerRadius = 20.dp, colors = kiyoriMistBackdropColors()),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            KiyoriSemanticIconBadge(
                                imageVector = Icons.Outlined.AutoAwesome,
                                tone = KiyoriSemanticTone.BLUE,
                                contentDescription = null,
                                containerSize = 36.dp,
                                iconSize = 19.dp,
                                toneIsAuthoritative = true,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.user_md_reset),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = settingsColors.primaryText,
                                )
                                Text(
                                    text = stringResource(R.string.user_md_editor_placeholder),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = settingsColors.secondaryText,
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = null,
                                tint = settingsColors.mutedIcon,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                KiyoriSettingsGroupCard(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                ) {
                    if (loadFailed) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            KiyoriStateMessage(
                                title = stringResource(R.string.assistant_ws_profile_error),
                                icon = Icons.Outlined.ErrorOutline,
                                iconTint = MaterialTheme.colorScheme.error,
                                iconContainerColor = MaterialTheme.colorScheme.errorContainer,
                                action = {
                                    FilledTonalButton(
                                        onClick = { attempt++ },
                                        shape = KiyoriUiShapes.control,
                                    ) {
                                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.toolbox_retry))
                                    }
                                },
                            )
                        }
                    } else if (loading) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    } else {
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (selectedTab == 0) {
                                BasicTextField(
                                    enabled = !saving,
                                    state = draftEditorState,
                                    scrollState = editorScrollState,
                                    modifier = Modifier.fillMaxSize().padding(16.dp),
                                    textStyle =
                                        MaterialTheme.typography.bodyMedium.copy(
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontFamily = FontFamily.Monospace
                                        ),
                                    outputTransformation = markdownSyntaxOutputTransformation,
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    decorator = { innerTextField ->
                                        Box(modifier = Modifier.fillMaxSize()) {
                                            if (draftMarkdown.isEmpty()) {
                                                Text(
                                                    text = stringResource(R.string.user_md_editor_placeholder),
                                                    style =
                                                        MaterialTheme.typography.bodyMedium.copy(
                                                            fontFamily = FontFamily.Monospace
                                                        ),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            innerTextField()
                                        }
                                    }
                                )
                                KiyoriScrollStateHandle(
                                    scrollState = editorScrollState,
                                    modifier = Modifier.fillMaxSize().padding(vertical = 8.dp),
                                )
                            } else if (draftMarkdown.isBlank()) {
                                Text(
                                    text = stringResource(R.string.user_md_preview_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.align(Alignment.Center).padding(24.dp)
                                )
                            } else {
                                Box(
                                    modifier =
                                        Modifier.fillMaxSize()
                                            .verticalScroll(previewScrollState)
                                            .padding(16.dp)
                                ) {
                                    MarkdownTextComposable(
                                        text = draftMarkdown,
                                        textColor = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                KiyoriScrollStateHandle(
                                    scrollState = previewScrollState,
                                    modifier = Modifier.fillMaxSize().padding(vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDiscardDialog) {
        KiyoriAlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(stringResource(R.string.user_md_unsaved_title)) },
            text = { Text(stringResource(R.string.user_md_unsaved_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onNavigateBack()
                    }
                ) {
                    Text(stringResource(R.string.user_md_discard))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(stringResource(R.string.cancel_action))
                }
            }
        )
    }

    if (showResetDialog) {
        KiyoriAlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text(stringResource(R.string.user_md_reset_title)) },
            text = { Text(stringResource(R.string.user_md_reset_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        draftEditorState.edit {
                            replace(0, length, UserProfileDocumentRepository.DEFAULT_TEMPLATE)
                            selection = TextRange(0)
                        }
                        selectedTab = 0
                        showResetDialog = false
                    }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) {
                    Text(stringResource(R.string.user_md_reset))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text(stringResource(R.string.cancel_action))
                }
            }
        )
    }

    archiveSheetMarkdown?.let { archive ->
        KiyoriModalBottomDrawer(onDismissRequest = { archiveSheetMarkdown = null }) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = UserProfileDocumentRepository.LEGACY_ARCHIVE_FILE_NAME,
                onClose = dismissDrawer,
                compact = true,
                showScrollHandle = true,
                footer = {
                    FilledTonalButton(
                        onClick = {
                            context.copyPlainTextToClipboard("Kiyori preferences", archive)
                            dismissDrawer()
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    localizedResources.getString(R.string.copied_to_clipboard)
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = KiyoriUiShapes.control,
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.copy_content))
                    }
                },
            ) {
                SelectionContainer {
                    Text(
                        text = archive,
                        style =
                            MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = FontFamily.Monospace
                            ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
