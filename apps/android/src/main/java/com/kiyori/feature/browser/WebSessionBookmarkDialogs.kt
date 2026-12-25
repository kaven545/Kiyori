package com.kiyori.feature.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BookmarkAddressConflict
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkDraft
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.browser.browser.normalizeWebSessionBookmarkUrl
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriPrimaryButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal data class WebSessionBookmarkFolderOption(
    val id: Long,
    val title: String,
    val depth: Int,
)

@Composable
internal fun WebSessionBookmarkEditorDialog(
    title: String,
    tone: WebSessionBrowserMenuTone,
    initialDraft: WebSessionBookmarkDraft,
    folderOptions: List<WebSessionBookmarkFolderOption>,
    onDismiss: () -> Unit,
    onConfirm: suspend (WebSessionBookmarkDraft) -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    var bookmarkTitle by remember(initialDraft) { mutableStateOf(initialDraft.title) }
    var bookmarkUrl by remember(initialDraft) { mutableStateOf(initialDraft.url) }
    var bookmarkIconUrl by remember(initialDraft) { mutableStateOf(initialDraft.iconUrl) }
    var selectedFolderId by remember(initialDraft) { mutableStateOf(initialDraft.folderId) }
    var typedFolder by remember(initialDraft) { mutableStateOf<String?>(null) }
    val selectedFolder = remember(selectedFolderId, folderOptions) {
        folderOptions.firstOrNull { it.id == selectedFolderId }
    }
    val folderMissing = typedFolder == null && selectedFolderId != null && selectedFolder == null
    val folderText = typedFolder ?: selectedFolder?.title ?: if (folderMissing) "" else "/"
    var showFolderPicker by remember { mutableStateOf(false) }
    var showIconField by remember(initialDraft) { mutableStateOf(initialDraft.iconUrl.isNotBlank()) }
    val scope = rememberCoroutineScope()
    var saving by remember(initialDraft) { mutableStateOf(false) }
    var saveError by remember(initialDraft) { mutableStateOf<String?>(null) }
    val writeError = stringResource(R.string.kiyori_settings_operation_failed)
    val validUrl = normalizeWebSessionBookmarkUrl(bookmarkUrl)

    WebSessionBrowserModalDialog(onDismissRequest = { if (!saving) onDismiss() }) {
        WebSessionBrowserDialogSurface(
            icon = Icons.Filled.Bookmark,
            tone = tone,
            title = title,
            modifier = Modifier.widthIn(min = 300.dp, max = 380.dp).heightIn(max = 620.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier =
                        Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    KiyoriOutlinedTextField(
                        value = bookmarkTitle,
                        onValueChange = { bookmarkTitle = it },
                        enabled = !saving,
                        label = { Text("网站名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    KiyoriOutlinedTextField(
                        value = bookmarkUrl,
                        onValueChange = { bookmarkUrl = it },
                        enabled = !saving,
                        label = { Text("网址") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        isError = bookmarkUrl.isNotBlank() && validUrl == null,
                        supportingText = {
                            Text(
                                if (bookmarkUrl.isNotBlank() && validUrl == null) {
                                    "请输入有效的 HTTP 或 HTTPS 网址"
                                } else {
                                    "支持 HTTP / HTTPS；未填写名称时使用网址"
                                },
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (showIconField) {
                        KiyoriOutlinedTextField(
                            value = bookmarkIconUrl,
                            onValueChange = { bookmarkIconUrl = it },
                            enabled = !saving,
                            label = { Text("网址图标") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        TextButton(
                            onClick = { showIconField = true },
                            enabled = !saving,
                            shape = KiyoriUiShapes.pill,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("自定义网站图标（可选）")
                        }
                    }
                    KiyoriOutlinedTextField(
                        value = folderText,
                        onValueChange = {
                            typedFolder = it
                            selectedFolderId = null
                            saveError = null
                        },
                        label = { Text("书签文件夹") },
                        isError = folderMissing,
                        supportingText = {
                            Text(
                                when {
                                    folderMissing -> "原文件夹已不存在，请重新选择"
                                    typedFolder != null && folderText.isNotBlank() && folderText.trim() != "/" ->
                                        "将在根目录使用或创建这个文件夹"
                                    else -> "输入名称或从列表选择，/ 表示根目录"
                                },
                            )
                        },
                        enabled = !saving,
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = { showFolderPicker = true }, enabled = !saving) {
                                Icon(Icons.Filled.ArrowDropDown, contentDescription = "选择书签文件夹")
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    saveError?.let { message ->
                        Surface(
                            shape = KiyoriUiShapes.small,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            border = BorderStroke(
                                KiyoriSurfaceTokens.outlineWidth,
                                MaterialTheme.colorScheme.error.copy(alpha = 0.35f),
                            ),
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = message,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
                if (saving) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                        color = KiyoriSemanticTone.BLUE.resolveColors().icon,
                        trackColor = mist.sunkenFill,
                    )
                }
                HorizontalDivider(
                    thickness = KiyoriSurfaceTokens.outlineWidth,
                    color = mist.rowDivider,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onDismiss,
                        enabled = !saving,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("取消")
                    }
                    KiyoriPrimaryButton(
                        text = "保存",
                        enabled = validUrl != null && !folderMissing && !saving,
                        onClick = {
                            if (saving) return@KiyoriPrimaryButton
                            val normalizedFolder = folderText.trim()
                            val newFolderTitle =
                                if (
                                    typedFolder != null &&
                                        normalizedFolder.isNotBlank() &&
                                        normalizedFolder != "/"
                                ) {
                                    normalizedFolder
                                } else {
                                    ""
                                }
                            val draft = WebSessionBookmarkDraft(
                                title = bookmarkTitle.trim(),
                                url = bookmarkUrl.trim(),
                                iconUrl = bookmarkIconUrl.trim(),
                                folderId = if (newFolderTitle.isBlank()) selectedFolderId else null,
                                newFolderTitle = newFolderTitle,
                            )
                            saving = true
                            saveError = null
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                try {
                                    onConfirm(draft)
                                    ensureActive()
                                    onDismiss()
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    AppLogger.e("WebSessionBookmarkEditor", "Bookmark write failed: ${failure.javaClass.simpleName}")
                                    saveError = if (failure is BookmarkAddressConflict) failure.message else writeError
                                } finally {
                                    saving = false
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    if (showFolderPicker) {
        WebSessionBookmarkFolderPickerDialog(
            options = folderOptions,
            tone = tone,
            onDismiss = { showFolderPicker = false },
            onSelect = { option ->
                selectedFolderId = option?.id
                typedFolder = null
                saveError = null
                showFolderPicker = false
            },
        )
    }
}

@Composable
private fun WebSessionBookmarkFolderPickerDialog(
    options: List<WebSessionBookmarkFolderOption>,
    tone: WebSessionBrowserMenuTone,
    onDismiss: () -> Unit,
    onSelect: (WebSessionBookmarkFolderOption?) -> Unit,
) {
    WebSessionBrowserModalDialog(onDismissRequest = onDismiss) {
        WebSessionBrowserDialogSurface(
            icon = Icons.Filled.Folder,
            tone = tone,
            title = "选择书签文件夹",
            modifier = Modifier.widthIn(min = 300.dp, max = 380.dp).heightIn(max = 520.dp),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                item(key = "root") {
                    WebSessionBookmarkPickerRow(
                        title = "/",
                        depth = 0,
                        tone = tone,
                        showDivider = options.isNotEmpty(),
                    ) { onSelect(null) }
                }
                itemsIndexed(options, key = { _, option -> option.id }) { index, option ->
                    WebSessionBookmarkPickerRow(
                        title = option.title,
                        depth = option.depth,
                        tone = tone,
                        showDivider = index != options.lastIndex,
                    ) { onSelect(option) }
                }
            }
        }
    }
}

@Composable
private fun WebSessionBookmarkPickerRow(
    title: String,
    depth: Int,
    tone: WebSessionBrowserMenuTone,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val toneColors = tone.resolveColors()
    val indent = (16 + depth.coerceIn(0, 5) * 16).dp
    Column {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = WebSessionBrowserPopupItemHeight)
                    .clickable(role = Role.Button, onClick = onClick)
                    .padding(start = indent, end = 18.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Folder,
                contentDescription = null,
                tint = toneColors.icon,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = if (depth <= 5) title else "第 ${depth + 1} 层 · $title",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (depth == 0) FontWeight.Medium else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = indent, end = 18.dp),
                thickness = KiyoriSurfaceTokens.outlineWidth,
                color = mist.rowDivider,
            )
        }
    }
}

@Composable
internal fun WebSessionBookmarkTextDialog(
    title: String,
    initialValue: String,
    confirmText: String = "确定",
    multiline: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: suspend (String) -> String?,
) {
    val mist = kiyoriMistBackdropColors()
    val scope = rememberCoroutineScope()
    val writeError = stringResource(R.string.kiyori_settings_operation_failed)
    var value by remember(initialValue) { mutableStateOf(initialValue) }
    var saving by remember(initialValue) { mutableStateOf(false) }
    var error by remember(initialValue) { mutableStateOf<String?>(null) }
    WebSessionBrowserModalDialog(onDismissRequest = { if (!saving) onDismiss() }) {
        WebSessionBrowserDialogSurface(
            icon = Icons.Filled.Bookmark,
            tone = WebSessionBrowserMenuTone.BOOKMARKS,
            title = title,
            modifier = Modifier.widthIn(min = 300.dp, max = 380.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.weight(1f, fill = false).fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                ) {
                    KiyoriOutlinedTextField(
                        value = value,
                        onValueChange = {
                            value = it
                            error = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !saving,
                        isError = error != null,
                        supportingText = error?.let { message -> { Text(message) } },
                        minLines = if (multiline) 5 else 1,
                        maxLines = if (multiline) 10 else 1,
                    )
                }
                if (saving) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                        color = KiyoriSemanticTone.BLUE.resolveColors().icon,
                        trackColor = mist.sunkenFill,
                    )
                }
                HorizontalDivider(
                    thickness = KiyoriSurfaceTokens.outlineWidth,
                    color = mist.rowDivider,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onDismiss,
                        enabled = !saving,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("取消")
                    }
                    KiyoriPrimaryButton(
                        text = confirmText,
                        enabled = value.isNotBlank() && !saving,
                        onClick = {
                            if (saving) return@KiyoriPrimaryButton
                            saving = true
                            error = null
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                try {
                                    val validationError = onConfirm(value.trim())
                                    ensureActive()
                                    if (validationError == null) onDismiss() else error = validationError
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    AppLogger.e("WebSessionBookmarkTextDialog", "Bookmark write failed: ${failure.javaClass.simpleName}")
                                    error = writeError
                                } finally {
                                    saving = false
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun WebSessionBookmarkOptionsDialog(
    title: String,
    options: List<String>,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    WebSessionBrowserModalDialog(onDismissRequest = onDismiss) {
        WebSessionBrowserDialogSurface(
            icon = Icons.Outlined.Tune,
            tone = WebSessionBrowserMenuTone.BOOKMARKS,
            title = title,
            modifier = Modifier.widthIn(min = 300.dp, max = 360.dp),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(options) { index, option ->
                    val interaction = remember { MutableInteractionSource() }
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = mist.cardFill,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .kiyoriPressScale(interaction)
                                .clip(KiyoriUiShapes.control)
                                .clickable(
                                    interactionSource = interaction,
                                    indication = ripple(),
                                    role = Role.Button,
                                    onClick = { onSelect(index) },
                                ),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = WebSessionBrowserPopupItemHeight)
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Text(
                                text = option,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun WebSessionBookmarkConfirmDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onConfirm: suspend () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val scope = rememberCoroutineScope()
    var committing by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    WebSessionBrowserModalDialog(onDismissRequest = { if (!committing) onDismiss() }) {
        WebSessionBrowserDialogSurface(
            icon = Icons.Filled.Warning,
            tone = WebSessionBrowserMenuTone.BOOKMARKS,
            title = title,
            modifier = Modifier.widthIn(min = 300.dp, max = 380.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    failure?.let { errorText ->
                        Surface(
                            shape = KiyoriUiShapes.small,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            border = BorderStroke(
                                KiyoriSurfaceTokens.outlineWidth,
                                MaterialTheme.colorScheme.error.copy(alpha = 0.35f),
                            ),
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = errorText,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
                if (committing) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                        color = KiyoriSemanticTone.RED.resolveColors().icon,
                        trackColor = mist.sunkenFill,
                    )
                }
                HorizontalDivider(
                    thickness = KiyoriSurfaceTokens.outlineWidth,
                    color = mist.rowDivider,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onDismiss,
                        enabled = !committing,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("取消")
                    }
                    KiyoriPrimaryButton(
                        text = "确认删除",
                        destructive = true,
                        enabled = !committing,
                        onClick = {
                            if (committing) return@KiyoriPrimaryButton
                            committing = true
                            failure = null
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                try {
                                    onConfirm()
                                    ensureActive()
                                    onDismiss()
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (changed: IllegalStateException) {
                                    failure = "书签已变化，请取消后重新选择"
                                } catch (error: Exception) {
                                    failure = "删除失败，请检查存储状态后重试"
                                } finally {
                                    committing = false
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}
