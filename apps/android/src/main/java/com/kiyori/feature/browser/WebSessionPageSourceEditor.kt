package com.kiyori.feature.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.FindReplace
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.graphics.drawable.toDrawable
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionPageSourceState
import com.kiyori.design.theme.KiyoriBottomBarGeometry
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.resolveColors
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import com.kiyori.feature.chat.webview.workspace.editor.CodeEditor
import com.kiyori.feature.chat.webview.workspace.editor.CodeFormatter
import com.kiyori.feature.chat.webview.workspace.editor.EditorInteractionState
import com.kiyori.feature.chat.webview.workspace.editor.NativeCodeEditor
import com.kiyori.runtime.browser.browser.BROWSER_PAGE_SOURCE_FORMAT_MAX_CHARS
import com.kiyori.runtime.browser.browser.BrowserPageSourceDiff
import com.kiyori.runtime.browser.browser.BrowserPageSourceLayoutStats
import com.kiyori.runtime.browser.browser.analyzeBrowserPageSourceLayout
import com.kiyori.runtime.browser.browser.browserPageSourceLineStartOffset
import com.kiyori.runtime.browser.browser.buildBrowserPageSourceDiff
import com.kiyori.ui.common.icons.KiyoriActionIcons
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriBottomBarRow
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriDialogOwnsScrim
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSheetIconButton

@Composable
internal fun WebSessionPageSourceEditor(
    state: WebSessionPageSourceState,
    onRequestBack: () -> Unit,
    onOpenAiDialogue: () -> Unit,
    onBufferChanged: (String) -> Unit,
    onCopy: () -> Unit,
    onReload: () -> Unit,
    onApply: () -> Unit,
    onKeepAndClose: () -> Unit,
    onDiscardAndClose: () -> Unit,
    onDismissExitPrompt: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var nativeEditor by remember { mutableStateOf<NativeCodeEditor?>(null) }
    var searchVisible by remember { mutableStateOf(false) }
    var replaceVisible by remember { mutableStateOf(false) }
    var searchIgnoreCase by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var lastMatchStart by remember { mutableIntStateOf(-1) }
    var lastMatchEnd by remember { mutableIntStateOf(-1) }
    var overflowExpanded by remember { mutableStateOf(false) }
    var reviewVisible by remember { mutableStateOf(false) }
    var applyConfirmationVisible by remember { mutableStateOf(false) }
    var reloadConfirmationVisible by remember { mutableStateOf(false) }
    var jumpToLineVisible by remember { mutableStateOf(false) }
    var jumpToLineInput by remember { mutableStateOf("") }
    var softWrap by rememberSaveable(state.sessionId, state.documentToken) {
        mutableStateOf(false)
    }
    // The warning is informational and dismissible for the current captured document; keeping
    // it local avoids writing UI-only state into the page-source or Browser Runtime owner.
    var longLineWarningVisible by
        remember(state.sessionId, state.documentToken) { mutableStateOf(true) }
    var editorInteractionState by remember { mutableStateOf(EditorInteractionState()) }
    val content = state.content
    val layoutStats =
        remember(content) {
            content?.let(::analyzeBrowserPageSourceLayout)
                ?: BrowserPageSourceLayoutStats(
                    lineCount = 0,
                    longestLineCharacters = 0,
                    longLineCount = 0,
                )
        }

    LaunchedEffect(state.sessionId, state.documentToken) {
        searchVisible = false
        searchQuery = ""
        replacement = ""
        lastMatchStart = -1
        lastMatchEnd = -1
        reviewVisible = false
        applyConfirmationVisible = false
        reloadConfirmationVisible = false
        jumpToLineVisible = false
        jumpToLineInput = ""
        editorInteractionState = EditorInteractionState()
    }

    PageSourceWindow(onRequestBack, modifier) {
        // 输入法属于源码 Dialog，必须读取该窗口的 Insets，不能复用后方 Activity 的值。
        val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val compact = maxHeight < 500.dp || imeVisible
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            PageSourceEditorHeader(
                title = stringResource(R.string.web_session_page_source),
                changed = state.hasChanges,
                editingEnabled =
                    content != null &&
                        nativeEditor != null &&
                        !state.isLoading &&
                        !state.isApplying,
                overflowExpanded = overflowExpanded,
                canFormat = content != null && content.length <= BROWSER_PAGE_SOURCE_FORMAT_MAX_CHARS,
                reloadSupported = state.applySupported,
                onBack = onRequestBack,
                onSearch = { searchVisible = !searchVisible },
                onOverflowExpandedChange = { overflowExpanded = it },
                onCopy = onCopy,
                onJumpToLine = {
                    jumpToLineInput = editorInteractionState.cursorLine.toString()
                    jumpToLineVisible = true
                },
                onFormat = {
                    content?.let { source ->
                        val formatted = CodeFormatter.format(source, "html")
                        if (formatted != source) {
                            nativeEditor?.replaceAllText(formatted)
                        }
                    }
                },
                onReload = {
                    if (state.hasChanges) {
                        reloadConfirmationVisible = true
                    } else {
                        onReload()
                    }
                },
            )
            if (!compact) PageSourceEditorMetadata(
                state = state,
                layoutStats = layoutStats,
                interactionState = editorInteractionState,
                softWrap = softWrap,
                onDismissLongLineWarning = { longLineWarningVisible = false },
                longLineWarningVisible = longLineWarningVisible,
            )
            if (content != null) {
                PageSourceEditorCommandBar(
                    softWrap = softWrap,
                    interactionState = editorInteractionState,
                    editingEnabled = !state.isApplying && nativeEditor != null,
                    canFormat =
                        !state.isApplying &&
                            content.length <= BROWSER_PAGE_SOURCE_FORMAT_MAX_CHARS,
                    onSoftWrapChanged = { softWrap = it },
                    onUndo = { nativeEditor?.undo() },
                    onRedo = { nativeEditor?.redo() },
                    onFormat = {
                        val formatted = CodeFormatter.format(content, "html")
                        if (formatted != content) {
                            nativeEditor?.replaceAllText(formatted)
                        }
                    },
                    onCopy = onCopy,
                    onJumpToLine = {
                        jumpToLineInput = editorInteractionState.cursorLine.toString()
                        jumpToLineVisible = true
                    },
                )
            }

            if (searchVisible && content != null) {
                val matchCount = remember(content, searchQuery, searchIgnoreCase) {
                    if (searchQuery.isEmpty()) 0
                    else countPageSourceMatches(content, searchQuery, searchIgnoreCase)
                }
                val currentMatchOrdinal = remember(content, searchQuery, searchIgnoreCase, lastMatchStart) {
                    if (searchQuery.isEmpty() || lastMatchStart < 0) 0
                    else pageSourceMatchOrdinal(content, searchQuery, lastMatchStart, searchIgnoreCase)
                }
                PageSourceEditorSearchBar(
                    query = searchQuery,
                    replacement = replacement,
                    replaceVisible = replaceVisible,
                    ignoreCase = searchIgnoreCase,
                    matchCount = matchCount,
                    currentMatchOrdinal = currentMatchOrdinal,
                    onQueryChanged = {
                        searchQuery = it
                        lastMatchStart = -1
                        lastMatchEnd = -1
                    },
                    onReplacementChanged = { replacement = it },
                    onToggleReplaceVisible = { replaceVisible = !replaceVisible },
                    onToggleIgnoreCase = {
                        searchIgnoreCase = !searchIgnoreCase
                        lastMatchStart = -1
                        lastMatchEnd = -1
                    },
                    onClose = {
                        searchVisible = false
                        replaceVisible = false
                        lastMatchStart = -1
                        lastMatchEnd = -1
                    },
                    onFindNext = {
                        val match =
                            selectNextPageSourceMatch(
                                editor = nativeEditor,
                                source = content,
                                query = searchQuery,
                                previousEnd = lastMatchEnd,
                                ignoreCase = searchIgnoreCase,
                            )
                        lastMatchStart = match?.start ?: -1
                        lastMatchEnd = match?.end ?: -1
                    },
                    onFindPrevious = {
                        val match =
                            selectPreviousPageSourceMatch(
                                editor = nativeEditor,
                                source = content,
                                query = searchQuery,
                                currentStart = lastMatchStart,
                                ignoreCase = searchIgnoreCase,
                            )
                        lastMatchStart = match?.start ?: -1
                        lastMatchEnd = match?.end ?: -1
                    },
                    onReplaceNext = {
                        val match =
                            findNextPageSourceMatch(
                                source = content,
                                query = searchQuery,
                                previousEnd = lastMatchEnd,
                                ignoreCase = searchIgnoreCase,
                            )
                        if (match != null) {
                            nativeEditor?.replaceRange(
                                start = match.start,
                                end = match.end,
                                replacement = replacement,
                            )
                            nativeEditor?.selectRange(match.start, match.start + replacement.length)
                            lastMatchStart = match.start
                            lastMatchEnd = match.start + replacement.length
                        }
                    },
                    onReplaceAll = {
                        if (searchQuery.isNotEmpty()) {
                            val replaced = content.replace(searchQuery, replacement, ignoreCase = searchIgnoreCase)
                            if (replaced != content) {
                                nativeEditor?.replaceAllText(replaced)
                            }
                            lastMatchStart = -1
                            lastMatchEnd = -1
                        }
                    },
                    replacementEnabled = !state.isApplying,
                )
            }

            state.statusMessage?.takeIf(String::isNotBlank)?.let { message ->
                val okColors = KiyoriSemanticTone.GREEN.resolveColors()
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                    shape = KiyoriUiShapes.control,
                    color = okColors.container.copy(alpha = 0.72f),
                    contentColor = okColors.content,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, okColors.icon.copy(alpha = 0.28f)),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                ) {
                    Text(
                        text = message,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            state.error?.takeIf { content != null && it.isNotBlank() }?.let { error ->
                val errColors = KiyoriSemanticTone.RED.resolveColors()
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                    shape = KiyoriUiShapes.control,
                    color = errColors.container.copy(alpha = 0.72f),
                    contentColor = errColors.content,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, errColors.icon.copy(alpha = 0.28f)),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                ) {
                    Text(
                        text = error,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            when {
                state.isLoading || content == null && state.error == null -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            color = WebSessionBrowserMenuTone.PAGE_SOURCE.resolveColors().icon,
                        )
                    }
                }
                content != null -> {
                    CodeEditor(
                        code = content,
                        language = "html",
                        onCodeChange = { updated ->
                            // Manual edits invalidate the previous match range; replacement actions
                            // restore their new range immediately after the editor mutation.
                            lastMatchStart = -1
                            lastMatchEnd = -1
                            onBufferChanged(updated)
                        },
                        readOnly = state.isApplying,
                        showLineNumbers = true,
                        initialCursorAtStart = true,
                        showScrollHandle = true,
                        softWrap = softWrap,
                        enableCompletion = true,
                        showSymbolBar = imeVisible,
                        symbolBarHeight = 36.dp,
                        editorRef = { editor -> nativeEditor = editor },
                        onInteractionStateChanged = { updated ->
                            editorInteractionState = updated
                        },
                        modifier = Modifier.weight(1f),
                    )
                    if (!imeVisible && state.applySupported) {
                        PageSourceEditorFooter(
                            canReview = state.baselineContent != null,
                            canApply =
                                state.applySupported &&
                                    state.hasChanges &&
                                    !state.isApplying,
                            showApply = state.applySupported,
                            isApplying = state.isApplying,
                            onOpenAiDialogue = onOpenAiDialogue,
                            onReview = { reviewVisible = true },
                            onApply = { applyConfirmationVisible = true },
                        )
                    }
                }
                else -> {
                    Box(Modifier.weight(1f).fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            WebSessionEmptyState(
                                icon = KiyoriActionIcons.source,
                                title = "无法读取网页源码",
                                message = state.error ?: "网页内容尚不可用",
                                tone = WebSessionBrowserMenuTone.PAGE_SOURCE,
                            )
                            if (state.applySupported) {
                                TextButton(
                                    onClick = onReload,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) { Text("重新读取") }
                            }
                        }
                    }
                }
            }
        }
    }

    if (reviewVisible) {
        val baseline = state.baselineContent.orEmpty()
        val revised = state.content.orEmpty()
        val diff = remember(baseline, revised) {
            buildBrowserPageSourceDiff(baseline, revised)
        }
        PageSourceDiffDialog(
            diff = diff,
            onDismiss = { reviewVisible = false },
        )
    }

    if (applyConfirmationVisible) {
        KiyoriAlertDialog(
            onDismissRequest = { applyConfirmationVisible = false },
            title = { Text(stringResource(R.string.web_session_source_apply_title)) },
            text = { Text(stringResource(R.string.web_session_source_apply_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        applyConfirmationVisible = false
                        onApply()
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.web_session_source_apply_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { applyConfirmationVisible = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }

    if (reloadConfirmationVisible) {
        KiyoriAlertDialog(
            onDismissRequest = { reloadConfirmationVisible = false },
            title = { Text(stringResource(R.string.web_session_source_reload_title)) },
            text = { Text(stringResource(R.string.web_session_source_reload_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        reloadConfirmationVisible = false
                        onReload()
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.web_session_source_reload_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { reloadConfirmationVisible = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }

    if (jumpToLineVisible && content != null) {
        val targetLine = jumpToLineInput.toIntOrNull()
        val targetLineValid = targetLine != null && targetLine in 1..layoutStats.lineCount
        KiyoriAlertDialog(
            onDismissRequest = { jumpToLineVisible = false },
            title = { Text(stringResource(R.string.web_session_source_jump_to_line)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    KiyoriOutlinedTextField(
                        value = jumpToLineInput,
                        onValueChange = { value ->
                            jumpToLineInput = value.filter(Char::isDigit)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.web_session_source_line_number)) },
                        supportingText = {
                            Text(
                                stringResource(
                                    R.string.web_session_source_total_lines,
                                    layoutStats.lineCount,
                                ),
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = jumpToLineInput.isNotBlank() && !targetLineValid,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val line = requireNotNull(targetLine)
                        val offset = browserPageSourceLineStartOffset(content, line)
                        nativeEditor?.selectRange(offset, offset)
                        jumpToLineVisible = false
                    },
                    enabled = targetLineValid,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.web_session_source_jump))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { jumpToLineVisible = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }

    if (state.exitPromptVisible) {
        KiyoriAlertDialog(
            onDismissRequest = onDismissExitPrompt,
            title = { Text(stringResource(R.string.web_session_source_leave_title)) },
            text = { Text(stringResource(R.string.web_session_source_leave_message)) },
            confirmButton = {
                TextButton(
                    onClick = onKeepAndClose,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.web_session_source_keep_edit))
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = onDiscardAndClose,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.web_session_source_discard_edit),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    TextButton(
                        onClick = onDismissExitPrompt,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.web_session_source_continue_edit))
                    }
                }
            },
        )
    }
}

@Composable
private fun PageSourceWindow(
    onRequestBack: () -> Unit,
    modifier: Modifier,
    content: @Composable BoxWithConstraintsScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onRequestBack,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        KiyoriDialogOwnsScrim()
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val mist = kiyoriMistBackdropColors()
        val chromeColor = mist.sheetFallbackFill
        SideEffect {
            window?.let { dialogWindow ->
                // 整页窗口持有自己的系统栏外观，退出后不污染 Activity 的全局状态。
                dialogWindow.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                dialogWindow.setBackgroundDrawable(chromeColor.toArgb().toDrawable())
                WindowCompat.getInsetsController(dialogWindow, dialogWindow.decorView).apply {
                    isAppearanceLightStatusBars = chromeColor.luminance() > 0.5f
                    isAppearanceLightNavigationBars = chromeColor.luminance() > 0.5f
                }
            }
        }
        Surface(
            modifier = modifier.fillMaxSize(),
            color = chromeColor,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize().kiyoriMistBackdrop(mist, glow = false),
                content = content,
            )
        }
    }
}

@Composable
private fun PageSourceEditorHeader(
    title: String,
    changed: Boolean,
    editingEnabled: Boolean,
    overflowExpanded: Boolean,
    canFormat: Boolean,
    reloadSupported: Boolean,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onOverflowExpandedChange: (Boolean) -> Unit,
    onCopy: () -> Unit,
    onJumpToLine: () -> Unit,
    onFormat: () -> Unit,
    onReload: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val changedColors = KiyoriSemanticTone.ORANGE.resolveColors()
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            KiyoriSheetIconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.back),
                modifier = Modifier.size(48.dp),
                onClick = onBack,
            )
            WebSessionBrowserMenuIconBadge(
                imageVector = KiyoriActionIcons.source,
                tone = WebSessionBrowserMenuTone.PAGE_SOURCE,
                contentDescription = null,
                containerSize = 32.dp,
                iconSize = 17.dp,
                shape = KiyoriUiShapes.control,
            )
            Row(
                modifier = Modifier.weight(1f).padding(start = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (changed) {
                    Text(
                        text = stringResource(R.string.web_session_source_status_edited),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = changedColors.content,
                        modifier = Modifier
                            .background(changedColors.container, KiyoriUiShapes.pill)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
            KiyoriSheetIconButton(
                icon = Icons.Outlined.Search,
                contentDescription = stringResource(R.string.web_session_userscript_editor_find),
                modifier = Modifier.size(48.dp),
                onClick = onSearch,
            )
            Box {
                KiyoriSheetIconButton(
                    icon = Icons.Outlined.MoreVert,
                    contentDescription = stringResource(R.string.more),
                    modifier = Modifier.size(48.dp),
                    onClick = { onOverflowExpandedChange(true) },
                )
                DropdownMenu(
                    expanded = overflowExpanded,
                    onDismissRequest = { onOverflowExpandedChange(false) },
                    shape = WebSessionBrowserPopupShape,
                    containerColor = mist.sheetFallbackFill,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.sheetHairline),
                    shadowElevation = WebSessionBrowserPopupElevation,
                ) {
                    WebSessionBrowserDropdownItem(
                        title = stringResource(R.string.web_session_copy_source),
                        onClick = {
                            onOverflowExpandedChange(false)
                            onCopy()
                        },
                        enabled = editingEnabled,
                    )
                    WebSessionBrowserDropdownItem(
                        title = stringResource(R.string.web_session_userscript_editor_format),
                        onClick = {
                            onOverflowExpandedChange(false)
                            onFormat()
                        },
                        enabled = editingEnabled && canFormat,
                    )
                    WebSessionBrowserDropdownItem(
                        title = stringResource(R.string.web_session_source_jump_to_line),
                        onClick = {
                            onOverflowExpandedChange(false)
                            onJumpToLine()
                        },
                        enabled = editingEnabled,
                    )
                    if (reloadSupported) {
                        WebSessionBrowserDropdownItem(
                            title = stringResource(R.string.web_session_source_reload),
                            onClick = {
                                onOverflowExpandedChange(false)
                                onReload()
                            },
                            enabled = editingEnabled,
                        )
                    }
                }
            }
        }
        HorizontalDivider(
            thickness = KiyoriSurfaceTokens.outlineWidth,
            color = mist.chromeHairline,
        )
    }
}

@Composable
private fun PageSourceEditorMetadata(
    state: WebSessionPageSourceState,
    layoutStats: BrowserPageSourceLayoutStats,
    interactionState: EditorInteractionState,
    softWrap: Boolean,
    longLineWarningVisible: Boolean,
    onDismissLongLineWarning: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val content = state.content
    val host =
        remember(state.pageUrl) {
            runCatching { state.pageUrl.toUri().host }
                .getOrNull()
                .orEmpty()
                .ifBlank { state.pageUrl }
        }
    val (stateLabel, stateTone) =
        when {
            state.hasChanges -> stringResource(R.string.web_session_source_status_edited) to KiyoriSemanticTone.ORANGE
            state.isRetainedEdit -> stringResource(R.string.web_session_source_status_retained) to KiyoriSemanticTone.PURPLE
            else -> stringResource(R.string.web_session_source_status_live_dom) to KiyoriSemanticTone.BLUE
        }
    val stateColors = stateTone.resolveColors()
    val cursorText =
        if (interactionState.selectionCharacters > 0) {
            "已选 ${interactionState.selectionCharacters}"
        } else {
            "L${interactionState.cursorLine}:${interactionState.cursorColumn}"
        }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stateLabel,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = stateColors.content,
            modifier = Modifier
                .background(stateColors.container, KiyoriUiShapes.pill)
                .padding(horizontal = 7.dp, vertical = 2.dp),
        )
        Text(
            text = "$host · ${layoutStats.lineCount}行 · ${content?.length ?: 0}字",
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (layoutStats.longLineCount > 0 && longLineWarningVisible && !softWrap) {
            val warningColors = KiyoriSemanticTone.ORANGE.resolveColors()
            Surface(
                shape = KiyoriUiShapes.pill,
                color = warningColors.container,
                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, warningColors.icon.copy(alpha = 0.28f)),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier = Modifier.clip(KiyoriUiShapes.pill).clickable(onClick = onDismissLongLineWarning),
            ) {
                Text(
                    text = "${layoutStats.longLineCount}长行 ×",
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                    fontWeight = FontWeight.Medium,
                    color = warningColors.content,
                )
            }
        }
        Surface(
            shape = KiyoriUiShapes.pill,
            color = mist.pillFill,
            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Text(
                text = cursorText,
                style = KiyoriTextStyles.tabular(KiyoriTextStyles.mono(MaterialTheme.typography.labelSmall)),
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun PageSourceEditorCommandBar(
    softWrap: Boolean,
    interactionState: EditorInteractionState,
    editingEnabled: Boolean,
    canFormat: Boolean,
    onSoftWrapChanged: (Boolean) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onFormat: () -> Unit,
    onCopy: () -> Unit,
    onJumpToLine: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(mist.chromeFill.copy(alpha = if (isDark) 0.30f else 0.42f)),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KiyoriCapsuleChip(
                label = stringResource(R.string.web_session_source_soft_wrap),
                selected = softWrap,
                enabled = true,
                compact = true,
                onClick = { onSoftWrapChanged(!softWrap) },
            )
            KiyoriCapsuleChip(
                label = stringResource(R.string.web_session_userscript_editor_undo),
                selected = false,
                icon = Icons.AutoMirrored.Filled.Undo,
                enabled = editingEnabled && interactionState.canUndo,
                compact = true,
                onClick = onUndo,
            )
            KiyoriCapsuleChip(
                label = stringResource(R.string.web_session_userscript_editor_redo),
                selected = false,
                icon = Icons.AutoMirrored.Filled.Redo,
                enabled = editingEnabled && interactionState.canRedo,
                compact = true,
                onClick = onRedo,
            )
            KiyoriCapsuleChip(
                label = stringResource(R.string.web_session_userscript_editor_format),
                selected = false,
                enabled = editingEnabled && canFormat,
                compact = true,
                onClick = onFormat,
            )
            KiyoriCapsuleChip(
                label = stringResource(R.string.web_session_copy_source),
                selected = false,
                enabled = true,
                compact = true,
                onClick = onCopy,
            )
            KiyoriCapsuleChip(
                label = stringResource(R.string.web_session_source_jump_to_line),
                selected = false,
                enabled = true,
                compact = true,
                onClick = onJumpToLine,
            )
        }
        HorizontalDivider(
            thickness = KiyoriSurfaceTokens.outlineWidth,
            color = mist.chromeHairline,
        )
    }
}

@Composable
private fun PageSourceEditorFooter(
    canReview: Boolean,
    canApply: Boolean,
    showApply: Boolean,
    isApplying: Boolean,
    onOpenAiDialogue: () -> Unit,
    onReview: () -> Unit,
    onApply: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(mist.chromeFill.copy(alpha = if (isDark) 0.45f else 0.58f)),
    ) {
        HorizontalDivider(
            thickness = KiyoriSurfaceTokens.outlineWidth,
            color = mist.chromeHairline,
        )
        KiyoriBottomBarRow(
            horizontalPadding = 10.dp,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PageSourceFooterAction(
                label = stringResource(R.string.web_session_ai_dialogue),
                tone = KiyoriSemanticTone.BLUE,
                enabled = true,
                onClick = onOpenAiDialogue,
                modifier = Modifier.weight(1f),
            )
            PageSourceFooterAction(
                label = stringResource(R.string.web_session_userscript_editor_view_diff),
                tone = KiyoriSemanticTone.ORANGE,
                enabled = canReview,
                onClick = onReview,
                modifier = Modifier.weight(1f),
            )
            if (showApply) {
                PageSourceFooterAction(
                    label =
                        if (isApplying) {
                            stringResource(R.string.web_session_source_applying)
                        } else {
                            stringResource(R.string.web_session_source_apply)
                        },
                    tone = KiyoriSemanticTone.GREEN,
                    enabled = canApply,
                    onClick = onApply,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun PageSourceFooterAction(
    label: String,
    tone: KiyoriSemanticTone,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = tone.resolveColors()
    val interaction = remember { MutableInteractionSource() }
    Surface(
        modifier =
            modifier
                .heightIn(min = maxOf(48.dp, KiyoriBottomBarGeometry.actionHeight.dp))
                .alpha(if (enabled) 1f else 0.38f)
                .kiyoriPressScale(interaction, enabled = enabled)
                .clip(KiyoriUiShapes.control)
                .clickable(
                    interactionSource = interaction,
                    indication = ripple(),
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                ),
        shape = KiyoriUiShapes.control,
        color = colors.container,
        contentColor = colors.content,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, colors.icon.copy(alpha = 0.28f)),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PageSourceEditorSearchBar(
    query: String,
    replacement: String,
    replaceVisible: Boolean,
    ignoreCase: Boolean,
    matchCount: Int,
    currentMatchOrdinal: Int,
    onQueryChanged: (String) -> Unit,
    onReplacementChanged: (String) -> Unit,
    onToggleReplaceVisible: () -> Unit,
    onToggleIgnoreCase: () -> Unit,
    onClose: () -> Unit,
    onFindPrevious: () -> Unit,
    onFindNext: () -> Unit,
    onReplaceNext: () -> Unit,
    onReplaceAll: () -> Unit,
    replacementEnabled: Boolean,
) {
    val mist = kiyoriMistBackdropColors()
    val noMatch = query.isNotEmpty() && matchCount == 0
    val countColors = if (noMatch) KiyoriSemanticTone.RED.resolveColors() else KiyoriSemanticTone.BLUE.resolveColors()
    KiyoriGlassCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
        cornerRadius = 16.dp,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PageSourceCompactField(
                    value = query,
                    onValueChange = onQueryChanged,
                    placeholder = stringResource(R.string.web_session_userscript_editor_find),
                    modifier = Modifier.weight(1f),
                )
                if (query.isNotEmpty()) {
                    Text(
                        text = if (matchCount == 0) "0" else if (currentMatchOrdinal > 0) "$currentMatchOrdinal/$matchCount" else "$matchCount",
                        style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                        fontWeight = FontWeight.SemiBold,
                        color = countColors.content,
                        modifier = Modifier
                            .background(countColors.container, KiyoriUiShapes.pill)
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
                KiyoriSheetIconButton(
                    icon = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.close),
                    modifier = Modifier.size(48.dp),
                    onClick = onClose,
                )
            }
            // 窄屏和大字体下让输入区独占一行，固定点击目标不能挤占查找文本的编辑空间。
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KiyoriCapsuleChip(
                    label = "Aa",
                    selected = !ignoreCase,
                    compact = true,
                    onClick = onToggleIgnoreCase,
                )
                PageSourceSearchAction(
                    label = stringResource(R.string.web_session_userscript_editor_previous),
                    icon = Icons.Filled.KeyboardArrowUp,
                    onClick = onFindPrevious,
                    enabled = query.isNotEmpty() && matchCount > 0,
                )
                PageSourceSearchAction(
                    label = stringResource(R.string.web_session_userscript_editor_next),
                    icon = Icons.Filled.KeyboardArrowDown,
                    onClick = onFindNext,
                    enabled = query.isNotEmpty() && matchCount > 0,
                )
                PageSourceSearchAction(
                    label = stringResource(R.string.web_session_userscript_editor_replace),
                    icon = Icons.Outlined.FindReplace,
                    onClick = onToggleReplaceVisible,
                    enabled = replacementEnabled,
                )
            }
            if (replaceVisible) {
                HorizontalDivider(
                    thickness = KiyoriSurfaceTokens.outlineWidth,
                    color = mist.rowDivider,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PageSourceCompactField(
                        value = replacement,
                        onValueChange = onReplacementChanged,
                        placeholder = stringResource(R.string.web_session_userscript_editor_replace),
                        modifier = Modifier.weight(1f),
                    )
                    PageSourceSearchAction(
                        label = stringResource(R.string.web_session_userscript_editor_replace_next),
                        icon = Icons.Outlined.FindReplace,
                        onClick = onReplaceNext,
                        enabled = query.isNotEmpty() && matchCount > 0 && replacementEnabled,
                    )
                    PageSourceSearchAction(
                        label = stringResource(R.string.web_session_userscript_editor_replace_all),
                        icon = Icons.Outlined.DoneAll,
                        onClick = onReplaceAll,
                        enabled = query.isNotEmpty() && matchCount > 0 && replacementEnabled,
                    )
                }
            }
        }
    }
}

@Composable
private fun PageSourceCompactField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    KiyoriSearchField(value, onValueChange, modifier, placeholder = placeholder)
}

@Composable
private fun PageSourceSearchAction(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    enabled: Boolean,
) {
    val interaction = remember { MutableInteractionSource() }
    // 固定48dp操作槽，避免上一项/替换全部的长标签挤掉窄屏输入区。
    IconButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        modifier = Modifier.size(48.dp).kiyoriPressScale(interaction, enabled = enabled),
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun PageSourceDiffDialog(
    diff: BrowserPageSourceDiff,
    onDismiss: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val addColors = KiyoriSemanticTone.GREEN.resolveColors()
    val delColors = KiyoriSemanticTone.RED.resolveColors()
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.web_session_source_diff_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text =
                        stringResource(
                            R.string.web_session_source_diff_summary,
                            diff.originalCharacters,
                            diff.revisedCharacters,
                            diff.originalLines,
                            diff.revisedLines,
                        ),
                    style = KiyoriTextStyles.tabular(MaterialTheme.typography.bodyMedium),
                )
                when {
                    diff.additions == 0 && diff.deletions == 0 ->
                        Text(stringResource(R.string.web_session_source_diff_unchanged))
                    diff.hasDetailedDiff -> {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "+${diff.additions ?: 0}",
                                style = KiyoriTextStyles.tabular(KiyoriTextStyles.mono(MaterialTheme.typography.labelSmall)),
                                fontWeight = FontWeight.SemiBold,
                                color = addColors.content,
                                modifier = Modifier
                                    .background(addColors.container, KiyoriUiShapes.pill)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                            Text(
                                text = "-${diff.deletions ?: 0}",
                                style = KiyoriTextStyles.tabular(KiyoriTextStyles.mono(MaterialTheme.typography.labelSmall)),
                                fontWeight = FontWeight.SemiBold,
                                color = delColors.content,
                                modifier = Modifier
                                    .background(delColors.container, KiyoriUiShapes.pill)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                            Text(
                                text = stringResource(
                                    R.string.web_session_source_diff_line_changes,
                                    diff.additions ?: 0,
                                    diff.deletions ?: 0,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        Surface(
                            shape = KiyoriUiShapes.control,
                            color = mist.sunkenFill,
                            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp,
                        ) {
                            Text(
                                text = diff.unifiedDiff,
                                modifier = Modifier.padding(10.dp),
                                style = KiyoriTextStyles.mono(MaterialTheme.typography.labelSmall),
                            )
                        }
                    }
                    else ->
                        Text(
                            text = stringResource(R.string.web_session_source_diff_large),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            fontStyle = FontStyle.Italic,
                        )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(android.R.string.ok))
            }
        },
    )
}

internal data class PageSourceMatch(
    val start: Int,
    val end: Int,
)

private fun selectNextPageSourceMatch(
    editor: NativeCodeEditor?,
    source: String,
    query: String,
    previousEnd: Int,
    ignoreCase: Boolean = false,
): PageSourceMatch? {
    val match = findNextPageSourceMatch(source, query, previousEnd, ignoreCase)
    if (match != null) {
        editor?.selectRange(match.start, match.end)
    }
    return match
}

private fun selectPreviousPageSourceMatch(
    editor: NativeCodeEditor?,
    source: String,
    query: String,
    currentStart: Int,
    ignoreCase: Boolean = false,
): PageSourceMatch? {
    val match = findPreviousPageSourceMatch(source, query, currentStart, ignoreCase)
    if (match != null) {
        editor?.selectRange(match.start, match.end)
    }
    return match
}

internal fun findNextPageSourceMatch(
    source: String,
    query: String,
    previousEnd: Int,
    ignoreCase: Boolean = false,
): PageSourceMatch? {
    if (query.isEmpty()) {
        return null
    }
    val searchFrom = previousEnd.coerceAtLeast(0)
    val next = source.indexOf(query, startIndex = searchFrom, ignoreCase = ignoreCase)
    val start = if (next >= 0) next else source.indexOf(query, ignoreCase = ignoreCase)
    return if (start >= 0) PageSourceMatch(start, start + query.length) else null
}

internal fun findPreviousPageSourceMatch(
    source: String,
    query: String,
    currentStart: Int,
    ignoreCase: Boolean = false,
): PageSourceMatch? {
    if (query.isEmpty()) {
        return null
    }
    val searchBefore =
        if (currentStart >= 0) {
            currentStart - 1
        } else {
            source.length
        }
    val previous = source.lastIndexOf(query, startIndex = searchBefore, ignoreCase = ignoreCase)
    val start = if (previous >= 0) previous else source.lastIndexOf(query, ignoreCase = ignoreCase)
    return if (start >= 0) PageSourceMatch(start, start + query.length) else null
}

private fun countPageSourceMatches(source: String, query: String, ignoreCase: Boolean): Int {
    if (query.isEmpty()) return 0
    var count = 0
    var index = source.indexOf(query, startIndex = 0, ignoreCase = ignoreCase)
    while (index >= 0) {
        count++
        index = source.indexOf(query, startIndex = index + query.length, ignoreCase = ignoreCase)
    }
    return count
}

private fun pageSourceMatchOrdinal(source: String, query: String, targetStart: Int, ignoreCase: Boolean): Int {
    if (query.isEmpty() || targetStart < 0) return 0
    var ordinal = 0
    var index = source.indexOf(query, startIndex = 0, ignoreCase = ignoreCase)
    while (index >= 0) {
        ordinal++
        if (index == targetStart) return ordinal
        if (index > targetStart) break
        index = source.indexOf(query, startIndex = index + query.length, ignoreCase = ignoreCase)
    }
    return 0
}
