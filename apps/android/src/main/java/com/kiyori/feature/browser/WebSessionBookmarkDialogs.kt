package com.kiyori.feature.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BookmarkAddressConflict
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkDraft
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.browser.browser.normalizeWebSessionBookmarkUrl
import com.kiyori.ui.components.KiyoriOutlinedTextField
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
                            .padding(20.dp),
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
                        supportingText = { Text(if (bookmarkUrl.isNotBlank() && validUrl == null) "请输入有效的 HTTP 或 HTTPS 网址" else "支持 HTTP / HTTPS；未填写名称时使用网址") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (showIconField) KiyoriOutlinedTextField(
                        value = bookmarkIconUrl,
                        onValueChange = { bookmarkIconUrl = it },
                        enabled = !saving,
                        label = { Text("网址图标") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    else TextButton(onClick = { showIconField = true }, enabled = !saving) { Text("自定义网站图标（可选）") }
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
                            Text(when {
                                folderMissing -> "原文件夹已不存在，请重新选择"
                                typedFolder != null && folderText.isNotBlank() && folderText.trim() != "/" ->
                                    "将在根目录使用或创建这个文件夹"
                                else -> "输入名称或从列表选择，/ 表示根目录"
                            })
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
                        Text(
                            text = message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (saving) LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = KiyoriSemanticTone.BLUE.resolveColors().icon,
                )
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss, enabled = !saving) { Text("取消") }
                    Button(
                        enabled = validUrl != null && !folderMissing && !saving,
                        onClick = {
                            if (saving) return@Button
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
                    ) {
                        Text("保存")
                    }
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
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp).padding(vertical = 8.dp),
            ) {
                item(key = "root") {
                    WebSessionBookmarkPickerRow(title = "/", depth = 0) { onSelect(null) }
                }
                items(options, key = { option -> option.id }) { option ->
                    WebSessionBookmarkPickerRow(option.title, option.depth) { onSelect(option) }
                }
            }
        }
    }
}

@Composable
private fun WebSessionBookmarkPickerRow(
    title: String,
    depth: Int,
    onClick: () -> Unit,
) {
    val indent = (20 + depth.coerceIn(0, 5) * 16).dp
    Column {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = WebSessionBrowserPopupItemHeight)
                    .clickable(onClick = onClick)
                    .padding(start = indent, end = 20.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = if (depth <= 5) title else "第 ${depth + 1} 层 · $title",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = indent, end = 20.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        )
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
                        .verticalScroll(rememberScrollState()).padding(20.dp),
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
                if (saving) LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = KiyoriSemanticTone.BLUE.resolveColors().icon,
                )
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss, enabled = !saving) { Text("取消") }
                    Button(
                        enabled = value.isNotBlank() && !saving,
                        onClick = {
                            if (saving) return@Button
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
                    ) { Text(confirmText) }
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
    WebSessionBrowserModalDialog(onDismissRequest = onDismiss) {
        WebSessionBrowserDialogSurface(
            icon = Icons.Outlined.Tune,
            tone = WebSessionBrowserMenuTone.BOOKMARKS,
            title = title,
            modifier = Modifier.widthIn(min = 300.dp, max = 360.dp),
        ) {
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp).padding(vertical = 8.dp)) {
                itemsIndexed(options) { index, option ->
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = WebSessionBrowserPopupItemHeight)
                                .clickable { onSelect(index) }
                                .padding(horizontal = 20.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(option, style = MaterialTheme.typography.bodyLarge)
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
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    Text(message, style = MaterialTheme.typography.bodyMedium)
                    failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
                if (committing) LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = KiyoriSemanticTone.BLUE.resolveColors().icon,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss, enabled = !committing) { Text("取消") }
                    TextButton(
                        enabled = !committing,
                        onClick = {
                            if (committing) return@TextButton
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
                    ) { Text("确认删除", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}
