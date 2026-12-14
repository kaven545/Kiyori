package com.kiyori.feature.settings.screens

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriScrollStateHandle
import com.kiyori.ui.components.KiyoriTopBarIconButton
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

    fun saveDocument() {
        if (saving || loading || !hasUnsavedChanges || exceedsLimit) return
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
    }

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.kiyori_ai_settings_user_profile),
        onBack = ::navigateBackSafely,
        snackbarHostState = snackbarHostState,
        headerAction = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                FilledTonalButton(
                    onClick = ::saveDocument,
                    enabled = !loading && hasUnsavedChanges && !exceedsLimit && !saving,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.save_action),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Box {
                    KiyoriTopBarIconButton(onClick = { showMoreMenu = true }) {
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
                            leadingIcon = { Icon(Icons.Default.Restore, contentDescription = null) },
                            onClick = {
                                showMoreMenu = false
                                showResetDialog = true
                            }
                        )
                        archiveMarkdown?.let { archive ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.user_md_legacy_archive)) },
                                leadingIcon = { Icon(Icons.Default.Archive, contentDescription = null) },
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
                    .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Column(
                modifier =
                    Modifier.align(Alignment.TopCenter)
                        .fillMaxHeight()
                        .widthIn(max = 840.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 紧凑说明卡
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Description,
                            contentDescription = null,
                            tint = kiyoriIconColor(Icons.Default.Description),
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.user_md_description),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // 精简双段切换（编辑 / 预览）+ 右侧字数与未保存状态胶囊
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    ) {
                        Row(modifier = Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            listOf(
                                Triple(0, Icons.Outlined.Edit, stringResource(R.string.user_md_edit_tab)),
                                Triple(1, Icons.Outlined.Visibility, stringResource(R.string.user_md_preview_tab)),
                            ).forEach { (idx, icon, label) ->
                                val isSel = selectedTab == idx
                                Surface(
                                    modifier = Modifier
                                        .clip(KiyoriUiShapes.extraSmall)
                                        .selectable(selected = isSel, role = Role.Tab, onClick = { selectedTab = idx }),
                                    shape = KiyoriUiShapes.extraSmall,
                                    color = if (isSel) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surface.copy(alpha = 0f),
                                    shadowElevation = if (isSel) 1.dp else 0.dp,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (isSel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    if (hasUnsavedChanges) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = stringResource(R.string.workspace_unsaved),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = if (exceedsLimit) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = "${draftMarkdown.length} / ${UserProfileDocumentRepository.MAX_CONTENT_CHARS}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (exceedsLimit) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                }

                // 空文档时提供一键插入推荐结构模板
                if (!loading && draftMarkdown.isBlank()) {
                    Surface(
                        onClick = {
                            draftEditorState.edit {
                                replace(0, length, UserProfileDocumentRepository.DEFAULT_TEMPLATE)
                                selection = TextRange(UserProfileDocumentRepository.DEFAULT_TEMPLATE.length)
                            }
                            selectedTab = 0
                        },
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.user_md_reset),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                ) {
                    if (loading) {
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
