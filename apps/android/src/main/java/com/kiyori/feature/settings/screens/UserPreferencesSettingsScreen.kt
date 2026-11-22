package com.kiyori.feature.settings.screens

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.app.ai.components.LocalSetScreenSoftInputMode
import com.kiyori.app.ai.components.LocalSetUseScreenImePadding
import com.kiyori.data.preferences.UserProfileDocumentRepository
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.settings.components.rememberMarkdownSyntaxOutputTransformation
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.common.displays.MarkdownTextComposable
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.kiyoriIconColor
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
    val setScreenSoftInputMode = LocalSetScreenSoftInputMode.current
    val setUseScreenImePadding = LocalSetUseScreenImePadding.current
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
    var selectedTab by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var archiveMarkdown by remember { mutableStateOf<String?>(null) }
    var archiveSheetMarkdown by remember { mutableStateOf<String?>(null) }

    val draftMarkdown = draftEditorState.text.toString()
    val hasUnsavedChanges = draftMarkdown != savedMarkdown
    val exceedsLimit = draftMarkdown.length > UserProfileDocumentRepository.MAX_CONTENT_CHARS

    SideEffect {
        if (isCurrentScreen) {
            // 用户资料是长文本编辑页，交给 AppContent 的唯一 IME owner 调整窗口并消费 inset，
            // 避免 adjustPan 与局部 imePadding 叠加后留下空白且让编辑器底部被键盘覆盖。
            setScreenSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            setUseScreenImePadding(true)
        }
    }

    LaunchedEffect(repository) {
        try {
            val loadedMarkdown = repository.load()
            savedMarkdown = loadedMarkdown
            draftEditorState.edit {
                replace(0, length, loadedMarkdown)
                selection = TextRange(0)
            }
            archiveMarkdown = repository.readLegacyArchive()
        } catch (error: Exception) {
            snackbarHostState.showSnackbar(error.message ?: error.javaClass.simpleName)
        } finally {
            loading = false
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

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.kiyori_ai_settings_user_profile),
        onBack = ::navigateBackSafely,
        snackbarHostState = snackbarHostState,
    ) { paddingValues ->
        Box(
            modifier =
                Modifier.fillMaxSize()
                    .padding(paddingValues)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Column(
                modifier =
                    Modifier.align(Alignment.TopCenter)
                        .fillMaxHeight()
                        .widthIn(max = 840.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Description,
                        contentDescription = null,
                        tint = kiyoriIconColor(Icons.Default.Description),
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.user_md_description),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            label = { Text(stringResource(R.string.user_md_edit_tab)) }
                        )
                        FilterChip(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            label = { Text(stringResource(R.string.user_md_preview_tab)) }
                        )
                        if (hasUnsavedChanges) {
                            Text(
                                text = stringResource(R.string.workspace_unsaved),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                if (saving) return@FilledTonalButton
                                saving = true
                                scope.launch {
                                    try {
                                        repository.save(draftMarkdown)
                                        savedMarkdown = draftMarkdown
                                        snackbarHostState.showSnackbar(
                                            localizedResources.getString(R.string.save_successful)
                                        )
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (error: Exception) {
                                        snackbarHostState.showSnackbar(
                                            error.message ?: error.javaClass.simpleName
                                        )
                                    } finally {
                                        saving = false
                                    }
                                }
                            },
                            enabled = !loading && hasUnsavedChanges && !exceedsLimit && !saving
                        ) {
                            if (saving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(Icons.Outlined.Save, contentDescription = null)
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.save_action))
                        }
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    if (loading) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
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
                                                .verticalScroll(rememberScrollState())
                                                .padding(16.dp)
                                    ) {
                                        MarkdownTextComposable(
                                            text = draftMarkdown,
                                            textColor = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier =
                                    Modifier.fillMaxWidth()
                                        .padding(start = 16.dp, end = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text =
                                        "${draftMarkdown.length} / ${UserProfileDocumentRepository.MAX_CONTENT_CHARS}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color =
                                        if (exceedsLimit) MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.weight(1f))
                                Box {
                                    IconButton(onClick = { showMoreMenu = true }) {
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
                                            text = { Text(stringResource(R.string.user_md_reset)) },
                                            leadingIcon = {
                                                Icon(Icons.Default.Restore, contentDescription = null)
                                            },
                                            onClick = {
                                                showMoreMenu = false
                                                showResetDialog = true
                                            }
                                        )
                                        archiveMarkdown?.let { archive ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(stringResource(R.string.user_md_legacy_archive))
                                                },
                                                leadingIcon = {
                                                    Icon(Icons.Default.Archive, contentDescription = null)
                                                },
                                                onClick = {
                                                    showMoreMenu = false
                                                    archiveSheetMarkdown = archive
                                                }
                                            )
                                        }
                                    }
                                }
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
        val archiveScrollState = rememberScrollState()
        KiyoriModalBottomDrawer(onDismissRequest = { archiveSheetMarkdown = null }) { dismissDrawer ->
            Column(
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = UserProfileDocumentRepository.LEGACY_ARCHIVE_FILE_NAME,
                    style = MaterialTheme.typography.titleLarge
                )
                SelectionContainer(
                    modifier =
                        Modifier.fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(archiveScrollState)
                ) {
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = {
                            context.copyPlainTextToClipboard("Kiyori preferences", archive)
                            dismissDrawer()
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    localizedResources.getString(R.string.copied_to_clipboard)
                                )
                            }
                        }
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.copy_content))
                    }
                }
            }
        }
    }
}
