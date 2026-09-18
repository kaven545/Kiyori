package com.ai.assistance.operit.ui.features.documents

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ai.assistance.operit.data.preferences.FileManagerPreferences
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.FileItem
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.fileManagerCategoryAccessKey
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.viewmodel.FileManagerCategoryCatalog
import com.kiyori.capability.files.FileManagerCategory
import com.kiyori.design.theme.KiyoriUiShapes
import kotlinx.coroutines.*

/** 只消费文件管理首页的文档索引，不切换文件管理分类、目录、选择或查询状态。 */
@Composable
internal fun DocumentSearchScreen(workspace: DocumentWorkspace, catalog: FileManagerCategoryCatalog?, onBack: () -> Unit,
    onContinue: () -> Unit, onWindows: () -> Unit, modifier: Modifier = Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val preferences = remember(context) { FileManagerPreferences.getInstance(context) }
    val settings by preferences.state.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    BackHandler(onBack = onBack)
    LaunchedEffect(Unit) { focus.requestFocus(); keyboard?.show() }
    LaunchedEffect(catalog, lifecycle, settings.showHiddenFiles, settings.showManuallyHiddenFiles, settings.manuallyHiddenFiles) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            catalog?.ensureLoaded(fileManagerCategoryAccessKey(context))
            awaitCancellation()
        }
    }
    val documents = catalog?.allIndex?.byCategory?.get(FileManagerCategory.DOCUMENT).orEmpty()
    val results = key(documents, query) {
        produceState<List<FileItem>?>(null) {
            if (query.isNotBlank()) delay(150)
            value = withContext(Dispatchers.Default) {
                documents.filterIndexed { index, file ->
                    if (index % 256 == 0) ensureActive()
                    query.isBlank() || file.name.contains(query.trim(), ignoreCase = true)
                }.sortedWith(compareBy<FileItem> { it.displayName.lowercase(java.util.Locale.ROOT) }.thenBy { it.name })
            }
        }.value
    }
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
            OutlinedTextField(query, { query = it }, Modifier.weight(1f).focusRequester(focus), singleLine = true,
                placeholder = { Text("搜索索引文档") }, shape = KiyoriUiShapes.field,
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, "清除搜索") } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }))
            IconButton(onClick = { catalog?.refresh() }, enabled = catalog != null && !catalog.loading) { Icon(Icons.Outlined.Refresh, "刷新文档索引") }
        }
        workspace.error?.let { DocumentFeedback(it, true, workspace::dismissError) }
        if (workspace.needsRecovery) {
            TextButton(onClick = { keyboard?.hide(); onWindows() }, modifier = Modifier.fillMaxWidth()) { Text("当前文档有未处理修改 · 查看已打开") }
        }
        if (catalog?.loading == true || results == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text("文件管理 · 内部存储文档 · ${results?.size ?: 0} 项", Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        catalog?.error?.let { message ->
            Surface(color = MaterialTheme.colorScheme.errorContainer) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
                    Text(message, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { catalog.refresh() }, enabled = !catalog.loading) { Text("重新读取索引") }
                }
            }
        }
        if ((catalog?.allIndex?.unreadableCount ?: 0) > 0) Text("部分目录不可读取，结果仅包含已有访问权限的文档。",
            Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider()
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (results?.isEmpty() == true && catalog?.loading != true && catalog?.error == null) item {
                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Outlined.FindInPage, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.outline)
                    Text(if (query.isBlank()) "索引中暂无文档" else "没有匹配的文档", style = MaterialTheme.typography.titleSmall)
                    Text("与文件管理首页的文档分类共用索引，可搜索文件名和所在路径。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(results.orEmpty(), key = { it.name }) { file ->
                Row(Modifier.fillMaxWidth().clickable(enabled = !workspace.operationInProgress, role = Role.Button) {
                    keyboard?.hide()
                    val source = file.fullPath ?: "${catalog?.allIndex?.root}/${file.name}"
                    workspace.open(source, file.displayName)
                    if (workspace.document?.source == source && workspace.document?.environment == null) onContinue()
                }.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Icon(documentIcon(DocumentKind.detect(file.displayName)), null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(file.displayName, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        Text(file.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (DocumentKind.detect(file.displayName) == null) Text("此格式暂未接入工作台", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
