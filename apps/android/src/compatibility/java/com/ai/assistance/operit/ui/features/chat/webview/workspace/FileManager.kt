package com.ai.assistance.operit.ui.features.chat.webview.workspace

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.TextSnippet
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.EditLocationAlt
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.DirectoryListingData
import com.ai.assistance.operit.core.tools.FileContentData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.chat.webview.workspace.isWorkspaceEntryNameValid
import com.kiyori.feature.chat.webview.workspace.workspaceMimeTypeForPath
import com.kiyori.feature.chat.webview.workspace.workspaceShouldOpenAsDirectPreview
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriFolderIcon
import com.kiyori.ui.components.KiyoriLazyListScrollHandle
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

// 目录条目数据类
data class DirectoryEntry(
        val name: String,
        val isDirectory: Boolean,
        val size: Long,
        val lastModified: String,
        val permissions: String
)

// 打开的文件信息
@Serializable
data class OpenFileInfo(
        val path: String,
        val content: String,
        val lastModified: Long,
        val name: String = File(path).name,
        val mimeType: String = ""
)

// 快速路径条目
data class QuickPathEntry(
        val name: String,
        val path: String,
        val icon: androidx.compose.ui.graphics.vector.ImageVector
)

/** 文件浏览器组件 - VSCode风格 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileBrowser(
        initialPath: String,
        environment: String? = null,
        onBindWorkspace: (suspend (String, String?) -> Unit)? = null,
        onCancel: () -> Unit,
        isManageMode: Boolean = false,
        onFileOpen: ((OpenFileInfo) -> Unit)? = null,
        projectFolderPaths: List<String> = emptyList(),
        applySystemBarInsets: Boolean = false,
) {
    val context = LocalContext.current
    val observableResources = LocalResources.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val toolHandler = remember { AIToolHandler.getInstance(context) }
    // executeTool 是同步入口；文件 provider 的 I/O 不应阻塞输入、滚动与取消反馈。
    suspend fun executeFileTool(tool: AITool) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        toolHandler.executeTool(tool)
    }
    val apiPreferences = remember { ApiPreferences.getInstance(context) }
    val safBookmarks by apiPreferences.safBookmarksFlow.collectAsState(initial = emptyList())
    var currentPath by remember { mutableStateOf(initialPath) }
    var currentEnvironment by remember { mutableStateOf(environment) }
    var fileList by remember { mutableStateOf<List<DirectoryEntry>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var isBinding by remember { mutableStateOf(false) }
    var hasReadableDirectory by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = isBinding) { }
    var operationError by remember { mutableStateOf<String?>(null) }
    var pendingDeletePath by remember { mutableStateOf<String?>(null) }
    val coroutineScope = rememberCoroutineScope()
    var showCreateFileDialog by remember { mutableStateOf(false) }
    var newFileName by remember { mutableStateOf("") }
    var pendingRepoBookmarkUri by remember { mutableStateOf<Uri?>(null) }
    var repoBookmarkNameInput by remember { mutableStateOf("") }
    var showRepoBookmarkNameDialog by remember { mutableStateOf(false) }
    var repoBookmarkNameError by remember { mutableStateOf<String?>(null) }
    var isSavingBookmark by remember { mutableStateOf(false) }
    var bookmarkToRemove by remember { mutableStateOf<ApiPreferences.SafBookmark?>(null) }
    // 用于控制长按上下文菜单的状态
    var contextMenuExpandedFor by remember { mutableStateOf<DirectoryEntry?>(null) }
    // 排序方式：0=名称, 1=大小, 2=修改时间
    var sortMode by remember { mutableIntStateOf(0) }
    var showSortMenu by remember { mutableStateOf(false) }
    // 是否显示隐藏文件（以.开头）
    var showHiddenFiles by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showPathJumpDialog by remember { mutableStateOf(false) }
    var pathJumpInput by remember { mutableStateOf("") }
    val fileListState = rememberLazyListState()


    fun queryRepoBookmarkName(uri: Uri): String {
        fun normalizeName(raw: String): String {
            return raw.trim()
                .lowercase(Locale.ROOT)
                .replace(Regex("\\s+"), "_")
                .ifBlank { "repo" }
        }

        val providerLabel =
            runCatching {
                val authority = uri.authority ?: return@runCatching null
                val provider = context.packageManager.resolveContentProvider(authority, 0)
                provider?.applicationInfo?.loadLabel(context.packageManager)?.toString()?.trim()
            }.getOrNull()

        val raw = providerLabel?.takeIf { it.isNotBlank() } ?: uri.authority ?: "repo"
        return normalizeName(raw)
    }

    val isSafEnv = remember(currentEnvironment) { currentEnvironment?.startsWith("repo:", ignoreCase = true) == true }

    fun joinPath(parent: String, child: String): String {
        val p = if (parent.isBlank()) "/" else parent
        return if (p.endsWith("/")) "$p$child" else "$p/$child"
    }

    fun parentPath(path: String): String? {
        val normalized = path.trimEnd('/').ifBlank { "/" }
        if (normalized == "/") return null
        val parent = normalized.substringBeforeLast('/', missingDelimiterValue = "")
        return if (parent.isBlank()) "/" else parent
    }

    fun withEnvParams(base: List<ToolParameter>, targetEnvironment: String? = currentEnvironment): List<ToolParameter> {
        if (targetEnvironment.isNullOrBlank()) return base
        return base + ToolParameter("environment", targetEnvironment)
    }

    // 快速路径定义
    val quickPaths = remember {
        listOf(
            QuickPathEntry(
                name = "Linux",
                path = "/",
                icon = Icons.Default.Terminal
            ),
            QuickPathEntry(
                name = "SDCard",
                path = Environment.getExternalStorageDirectory().absolutePath,
                icon = Icons.Default.SdCard
            ),
            QuickPathEntry(
                name = "Workspace",
                path = File(context.filesDir, "workspace").absolutePath,
                icon = Icons.Default.Folder
            )
        )
    }

    suspend fun readDirectory(path: String, targetEnvironment: String?) {
        val result = executeFileTool(AITool("list_files", withEnvParams(listOf(ToolParameter("path", path)), targetEnvironment)))
        check(result.success && result.result is DirectoryListingData) {
            result.error ?: observableResources.getString(R.string.file_manager_operation_failed)
        }
        val listing = result.result
        fileList = listing.entries.map { DirectoryEntry(it.name, it.isDirectory, it.size, it.lastModified, it.permissions) }
        currentPath = path
        currentEnvironment = targetEnvironment
        hasReadableDirectory = true
        contextMenuExpandedFor = null
    }

    fun loadDirectory(path: String, targetEnvironment: String? = currentEnvironment) {
        if (isLoading) return
        isLoading = true
        hasReadableDirectory = false
        operationError = null
        coroutineScope.launch {
            try {
                readDirectory(path, targetEnvironment)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLogger.e("WorkspaceFileBrowser", "Failed to list directory", error)
                operationError = observableResources.getString(R.string.file_manager_operation_failed)
            } finally {
                isLoading = false
            }
        }
    }

    val addSafLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            try {
                context.contentResolver.takePersistableUriPermission(uri, flags)
            } catch (error: Exception) {
                AppLogger.e("WorkspaceFileBrowser", "Failed to persist directory permission", error)
                operationError = observableResources.getString(R.string.workspace_bookmark_permission_failed)
                return@rememberLauncherForActivityResult
            }
            pendingRepoBookmarkUri = uri
            repoBookmarkNameInput = queryRepoBookmarkName(uri)
            showRepoBookmarkNameDialog = true
        }
    }

    if (showRepoBookmarkNameDialog) {
        KiyoriAlertDialog(
            onDismissRequest = {
                if (isSavingBookmark) return@KiyoriAlertDialog
                showRepoBookmarkNameDialog = false
                pendingRepoBookmarkUri = null
                repoBookmarkNameError = null
            },
            title = { Text(stringResource(R.string.repo_bookmark_name)) },
            text = {
                KiyoriOutlinedTextField(
                    value = repoBookmarkNameInput,
                    enabled = !isSavingBookmark,
                    onValueChange = {
                        repoBookmarkNameInput = it
                        repoBookmarkNameError = null
                    },
                    label = { Text(stringResource(R.string.repo_bookmark_name_label)) },
                    singleLine = true,
                    isError = repoBookmarkNameError != null,
                    supportingText = repoBookmarkNameError?.let { msg -> { Text(msg) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !isSavingBookmark,
                    onClick = {
                        val uri = pendingRepoBookmarkUri
                        val name = repoBookmarkNameInput.trim()
                        if (uri == null) {
                            showRepoBookmarkNameDialog = false
                            pendingRepoBookmarkUri = null
                            repoBookmarkNameError = null
                            return@TextButton
                        }

                        if (name.isEmpty()) {
                            repoBookmarkNameError = observableResources.getString(R.string.repo_bookmark_name_empty)
                            return@TextButton
                        }

                        val nameExists = safBookmarks.any {
                            it.uri != uri.toString() && it.name.equals(name, ignoreCase = true)
                        }
                        if (nameExists) {
                            repoBookmarkNameError = observableResources.getString(R.string.repo_bookmark_name_exists)
                            return@TextButton
                        }

                        isSavingBookmark = true
                        coroutineScope.launch {
                            try {
                                apiPreferences.addSafBookmark(uri.toString(), name)
                                showRepoBookmarkNameDialog = false
                                pendingRepoBookmarkUri = null
                                repoBookmarkNameError = null
                                loadDirectory("/", "repo:$name")
                            } catch (error: kotlinx.coroutines.CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                AppLogger.e("WorkspaceFileBrowser", "Failed to save directory bookmark", error)
                                repoBookmarkNameError = observableResources.getString(R.string.file_manager_operation_failed)
                            } finally {
                                isSavingBookmark = false
                            }
                        }
                    }
                ) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = {
                TextButton(
                    enabled = !isSavingBookmark,
                    onClick = {
                        showRepoBookmarkNameDialog = false
                        pendingRepoBookmarkUri = null
                        repoBookmarkNameError = null
                    }
                ) { Text(stringResource(android.R.string.cancel)) }
            }
        )
    }

    fun createNewFile(fileName: String, isDirectory: Boolean) {
        if (isLoading) return
        val name = fileName.trim()
        if (!isWorkspaceEntryNameValid(name) || fileList.any { it.name == name }) {
            operationError = observableResources.getString(R.string.workspace_entry_name_invalid)
            return
        }
        val directory = currentPath
        val targetEnvironment = currentEnvironment
        val path = if (isSafEnv) joinPath(directory, name) else File(directory, name).path
        isLoading = true
        operationError = null
        coroutineScope.launch {
            try {
                // 创建前再次读取实际存在性，不能用陈旧列表把已有文件写成空文件。
                val exists = executeFileTool(AITool("file_exists", withEnvParams(listOf(ToolParameter("path", path)), targetEnvironment)))
                val existsData = exists.result as? com.ai.assistance.operit.core.tools.FileExistsData
                check(exists.success && existsData != null && !existsData.exists)
                val tool = if (isDirectory) {
                    AITool("make_directory", withEnvParams(listOf(ToolParameter("path", path)), targetEnvironment))
                } else {
                    AITool("write_file", withEnvParams(listOf(ToolParameter("path", path), ToolParameter("content", "")), targetEnvironment))
                }
                val result = executeFileTool(tool)
                check(result.success) { result.error ?: observableResources.getString(R.string.file_manager_operation_failed) }
                showCreateFileDialog = false
                newFileName = ""
                readDirectory(directory, targetEnvironment)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLogger.e("WorkspaceFileBrowser", "Failed to create entry", error)
                operationError = observableResources.getString(R.string.workspace_entry_create_failed)
            } finally {
                isLoading = false
            }
        }
    }

    fun deleteFile(filePath: String) {
        if (isLoading) return
        val directory = currentPath
        val targetEnvironment = currentEnvironment
        isLoading = true
        operationError = null
        coroutineScope.launch {
            try {
                val result = executeFileTool(AITool("delete_file", withEnvParams(listOf(
                    ToolParameter("path", filePath), ToolParameter("recursive", "true"),
                ), targetEnvironment)))
                check(result.success) { result.error ?: observableResources.getString(R.string.file_manager_operation_failed) }
                pendingDeletePath = null
                readDirectory(directory, targetEnvironment)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLogger.e("WorkspaceFileBrowser", "Failed to delete entry", error)
                operationError = observableResources.getString(R.string.file_manager_operation_failed)
            } finally {
                isLoading = false
            }
        }
    }

    fun openFile(filePath: String) {
        if (isLoading) return
        isLoading = true
        operationError = null
        coroutineScope.launch {
            try {
                val mimeType = workspaceMimeTypeForPath(filePath)
                val lastModified = if (!currentEnvironment.isNullOrBlank()) System.currentTimeMillis() else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { File(filePath).lastModified() }

                if (workspaceShouldOpenAsDirectPreview(filePath)) {
                    onFileOpen?.invoke(
                        OpenFileInfo(
                            path = filePath,
                            content = "",
                            lastModified = lastModified,
                            mimeType = mimeType
                        )
                    )
                    return@launch
                }

                val tool = AITool("read_file_full", withEnvParams(listOf(ToolParameter("path", filePath))))
                AppLogger.d("WorkspaceFileBrowser", "execute read_file_full path=$filePath env=$currentEnvironment")
                val result = executeFileTool(tool)
                AppLogger.d("WorkspaceFileBrowser", "result read_file_full success=${result.success} error=${result.error}")
                if (result.success && result.result is FileContentData) {
                    val fileContentData = result.result
                    val content = fileContentData.content
                    val openFileInfo = OpenFileInfo(
                        path = filePath,
                        content = content,
                        lastModified = lastModified,
                        mimeType = mimeType
                    )
                    onFileOpen?.invoke(openFileInfo)
                } else {
                    operationError = observableResources.getString(R.string.file_manager_operation_failed)
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLogger.e("WorkspaceFileBrowser", "Failed to open file", error)
                operationError = observableResources.getString(R.string.file_manager_operation_failed)
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(initialPath, environment) { loadDirectory(initialPath, environment) }

    if (showPathJumpDialog) {
        KiyoriAlertDialog(
            onDismissRequest = { showPathJumpDialog = false },
            title = { Text(stringResource(R.string.workspace_browser_jump_path)) },
            text = {
                KiyoriOutlinedTextField(
                    value = pathJumpInput,
                    onValueChange = { pathJumpInput = it },
                    label = { Text(stringResource(R.string.workspace_browser_jump_path_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    enabled = pathJumpInput.trim().startsWith("/"),
                    onClick = {
                        val target = pathJumpInput.trim().ifBlank { "/" }
                        showPathJumpDialog = false
                        loadDirectory(target, currentEnvironment)
                    },
                ) { Text(stringResource(R.string.workspace_browser_jump_action)) }
            },
            dismissButton = {
                TextButton(onClick = { showPathJumpDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showCreateFileDialog) {
        KiyoriAlertDialog(
                onDismissRequest = { if (!isLoading) showCreateFileDialog = false },
                title = { Text(stringResource(R.string.file_manager_create_new_file)) },
                text = {
                    Column {
                        KiyoriOutlinedTextField(
                                value = newFileName,
                                enabled = !isLoading,
                                onValueChange = { newFileName = it; operationError = null },
                                isError = operationError != null,
                                supportingText = operationError?.let { msg -> { Text(msg) } },
                                label = { Text(stringResource(R.string.file_manager_file_name)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
                confirmButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                                enabled = !isLoading && isWorkspaceEntryNameValid(newFileName.trim()),
                                onClick = {
                                    if (newFileName.isNotEmpty()) {
                                        createNewFile(newFileName, false)
                                    }
                                }
                        ) { Text(stringResource(R.string.file_manager_create_file)) }
                        TextButton(
                                enabled = !isLoading && isWorkspaceEntryNameValid(newFileName.trim()),
                                onClick = {
                                    if (newFileName.isNotEmpty()) {
                                        createNewFile(newFileName, true)
                                    }
                                }
                        ) { Text(stringResource(R.string.file_manager_create_folder)) }
                    }
                },
                dismissButton = {
                    TextButton(enabled = !isLoading, onClick = { showCreateFileDialog = false }) { Text(stringResource(R.string.file_manager_cancel)) }
                }
        )
    }

    bookmarkToRemove?.let { bookmark ->
        KiyoriAlertDialog(
            onDismissRequest = { if (!isSavingBookmark) bookmarkToRemove = null },
            title = { Text(stringResource(R.string.repo_bookmark_delete)) },
            text = { Column {
                Text(stringResource(R.string.workspace_bookmark_remove_confirm, bookmark.name))
                operationError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            } },
            confirmButton = {
                TextButton(enabled = !isSavingBookmark, onClick = {
                    isSavingBookmark = true
                    coroutineScope.launch {
                        try {
                            if (com.kiyori.data.repository.ChatHistoryManager.getInstance(context)
                                    .isWorkspaceEnvironmentBound("repo:${bookmark.name}")) {
                                operationError = observableResources.getString(R.string.workspace_bookmark_in_use)
                                return@launch
                            }
                            // 系统目录授权也可能被其他功能使用，不随快捷书签一起撤销。
                            apiPreferences.removeSafBookmark(bookmark.uri)
                            bookmarkToRemove = null
                            if (currentEnvironment == "repo:${bookmark.name}") loadDirectory(initialPath, environment)
                        } catch (error: kotlinx.coroutines.CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            AppLogger.e("WorkspaceFileBrowser", "Failed to remove directory bookmark", error)
                            operationError = observableResources.getString(R.string.file_manager_operation_failed)
                        } finally {
                            isSavingBookmark = false
                        }
                    }
                }) { Text(stringResource(R.string.repo_bookmark_delete)) }
            },
            dismissButton = { TextButton(enabled = !isSavingBookmark, onClick = { bookmarkToRemove = null }) {
                Text(stringResource(R.string.cancel))
            } },
        )
    }

    pendingDeletePath?.let { path ->
        KiyoriAlertDialog(
            onDismissRequest = { if (!isLoading) pendingDeletePath = null },
            title = { Text(stringResource(R.string.file_manager_delete)) },
            text = { Column {
                Text(stringResource(R.string.workspace_entry_delete_confirm, path))
                operationError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            } },
            confirmButton = { TextButton(enabled = !isLoading, onClick = { deleteFile(path) }) {
                Text(stringResource(R.string.file_manager_delete), color = MaterialTheme.colorScheme.error)
            } },
            dismissButton = { TextButton(enabled = !isLoading, onClick = { pendingDeletePath = null }) {
                Text(stringResource(R.string.cancel))
            } },
        )
    }

    contextMenuExpandedFor?.let { entry ->
        val entryPath = if (isSafEnv) joinPath(currentPath, entry.name) else File(currentPath, entry.name).path
        KiyoriModalBottomDrawer(
            onDismissRequest = { contextMenuExpandedFor = null },
        ) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = entry.name,
                onClose = dismissDrawer,
                compact = true,
            ) {
                Text(
                    text = entryPath,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
                Column(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                clipboard.setText(AnnotatedString(entryPath))
                                contextMenuExpandedFor = null
                            }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(20.dp))
                        Text(stringResource(R.string.copy), style = MaterialTheme.typography.bodyMedium)
                    }
                    if (isManageMode) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    pendingDeletePath = entryPath
                                    operationError = null
                                    contextMenuExpandedFor = null
                                }
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                stringResource(R.string.file_manager_delete),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }

    val browserSurfaces = kiyoriSurfaceColors()
    Box(
            modifier =
                    Modifier.fillMaxSize()
                            .background(browserSurfaces.groupedPage)
                            .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    enabled = true,
                                    onClick = {}
                            )
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (applySystemBarInsets) Modifier.statusBarsPadding() else Modifier),
                ) {
                    operationError?.let {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = KiyoriUiShapes.small,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = it,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                    // 顶部路径栏（返回按钮 + 环境徽标 + 滚动绝对路径 + 直达跳转按钮 + 操作键）
                    Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (!isManageMode) {
                            IconButton(
                                enabled = !isBinding,
                                onClick = onCancel,
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.back),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        val envBadgeText = when {
                            currentEnvironment.isNullOrBlank() -> stringResource(R.string.workspace_env_android)
                            currentEnvironment.equals("linux", ignoreCase = true) -> stringResource(R.string.workspace_env_linux)
                            else -> currentEnvironment!!.removePrefix("repo:")
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = envBadgeText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }

                        val breadcrumbScroll = rememberScrollState()
                        val pathSegments = remember(currentPath) {
                            val clean = currentPath.trim().ifBlank { "/" }
                            if (clean == "/") listOf("/" to "/")
                            else buildList {
                                add("/" to "/")
                                var acc = ""
                                clean.trim('/').split('/').filter { it.isNotEmpty() }.forEach { seg ->
                                    acc = "$acc/$seg"
                                    add(seg to acc)
                                }
                            }
                        }
                        LaunchedEffect(currentPath) {
                            breadcrumbScroll.animateScrollTo(breadcrumbScroll.maxValue)
                        }

                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(breadcrumbScroll),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            pathSegments.forEachIndexed { idx, (segLabel, fullPath) ->
                                if (idx > 0) {
                                    Text(
                                        text = "/",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    )
                                }
                                val isCurrent = idx == pathSegments.lastIndex
                                Surface(
                                    onClick = { if (!isCurrent) loadDirectory(fullPath, currentEnvironment) },
                                    shape = KiyoriUiShapes.extraSmall,
                                    color = if (isCurrent) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface.copy(alpha = 0f),
                                ) {
                                    Text(
                                        text = segLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isCurrent) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }

                        // 搜索展开/收起按钮
                        IconButton(
                            onClick = {
                                showSearchBar = !showSearchBar
                                if (!showSearchBar) searchQuery = ""
                            },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Search,
                                contentDescription = stringResource(R.string.search),
                                modifier = Modifier.size(18.dp),
                                tint = if (showSearchBar || searchQuery.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        if (!isSafEnv) {
                            IconButton(
                                onClick = {
                                    pathJumpInput = currentPath
                                    showPathJumpDialog = true
                                },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    Icons.Outlined.EditLocationAlt,
                                    contentDescription = stringResource(R.string.workspace_browser_jump_path),
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        // 显示/隐藏隐藏文件按钮
                        IconButton(
                                onClick = { showHiddenFiles = !showHiddenFiles },
                                modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                    if (showHiddenFiles) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showHiddenFiles) stringResource(R.string.file_manager_hide_dot_files) else stringResource(R.string.file_manager_show_dot_files),
                                    modifier = Modifier.size(18.dp),
                                    tint = if (showHiddenFiles) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // 排序按钮
                        Box {
                            IconButton(
                                    onClick = { showSortMenu = true },
                                    modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                        Icons.AutoMirrored.Outlined.Sort,
                                        contentDescription = stringResource(R.string.file_manager_sort),
                                        modifier = Modifier.size(18.dp)
                                )
                            }

                            com.kiyori.ui.components.KiyoriPopupMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false }
                            ) {
                                com.kiyori.ui.components.KiyoriMenuItem(
                                        text = { Text(stringResource(R.string.file_manager_sort_name)) },
                                        selected = sortMode == 0,
                                        onClick = { sortMode = 0; showSortMenu = false }
                                )
                                com.kiyori.ui.components.KiyoriMenuItem(
                                        text = { Text(stringResource(R.string.file_manager_sort_size)) },
                                        selected = sortMode == 1,
                                        onClick = { sortMode = 1; showSortMenu = false }
                                )
                                com.kiyori.ui.components.KiyoriMenuItem(
                                        text = { Text(stringResource(R.string.file_manager_sort_by_modified)) },
                                        selected = sortMode == 2,
                                        onClick = { sortMode = 2; showSortMenu = false }
                                )
                            }
                        }

                        if (isManageMode) {
                            IconButton(
                                    onClick = { showCreateFileDialog = true },
                                    modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                        Icons.Outlined.Add,
                                        contentDescription = stringResource(R.string.file_manager_new),
                                        modifier = Modifier.size(18.dp)
                                )
                            }

                            IconButton(
                                    onClick = { loadDirectory(currentPath) },
                                    modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                        Icons.Outlined.Refresh,
                                        contentDescription = stringResource(R.string.file_manager_refresh),
                                        modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    if (showSearchBar || searchQuery.isNotBlank()) {
                        KiyoriSearchField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            placeholder = stringResource(R.string.search),
                            leadingIcon = { Icon(Icons.Outlined.Search, null, modifier = Modifier.size(18.dp)) },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Outlined.Clear, stringResource(R.string.clear_search), modifier = Modifier.size(18.dp))
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }

                    // 快速路径栏（含环境快捷入口、当前项目目录与 SAF 书签）
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(quickPaths.filter { !isManageMode ||
                            (if (environment == "linux") it.name == "Linux" else environment == null && it.name != "Linux")
                        }) { quickPath ->
                            QuickPathChip(
                                entry = quickPath,
                                isActive =
                                    if (quickPath.name == "Linux") {
                                        currentEnvironment == "linux" && currentPath.startsWith(quickPath.path)
                                    } else {
                                        currentEnvironment == null && currentPath.startsWith(quickPath.path)
                                    },
                                onClick = {
                                    if (quickPath.name == "Linux") {
                                        loadDirectory("/", "linux")
                                        return@QuickPathChip
                                    }

                                    val pathFile = File(quickPath.path)
                                    if (pathFile.exists() && pathFile.isDirectory) {
                                        loadDirectory(quickPath.path, null)
                                    }
                                }
                            )
                        }

                        if (!isManageMode && projectFolderPaths.isNotEmpty()) {
                            items(projectFolderPaths.distinct()) { projPath ->
                                val label = projPath.substringAfterLast('/').ifBlank { projPath }
                                val isLocal = File(projPath).let { it.isAbsolute && it.exists() && it.isDirectory }
                                val inferredEnv = if (isLocal) null else if (
                                    projPath.startsWith("/root") || projPath.startsWith("/home") || projPath.startsWith("/opt")
                                ) "linux" else null
                                QuickPathChip(
                                    entry = QuickPathEntry(name = label, path = projPath, icon = Icons.Default.FolderSpecial),
                                    isActive = currentPath == projPath && currentEnvironment == inferredEnv,
                                    onClick = { loadDirectory(projPath, inferredEnv) },
                                )
                            }
                        }

                        items(safBookmarks.filter { !isManageMode || environment == "repo:${it.name}" }) { bookmark ->
                            var menuExpanded by remember(bookmark.uri) { mutableStateOf(false) }
                            val repoEnv = remember(bookmark.name) { "repo:${bookmark.name}" }
                            Box {
                                QuickPathChipWithLongPress(
                                    entry = QuickPathEntry(name = bookmark.name, path = "/", icon = Icons.Default.Folder),
                                    isActive = currentEnvironment == repoEnv,
                                    onClick = {
                                        loadDirectory("/", repoEnv)
                                    },
                                    onLongPress = { if (!isManageMode && !isLoading) menuExpanded = true }
                                )
                                com.kiyori.ui.components.KiyoriPopupMenu(
                                    expanded = menuExpanded,
                                    onDismissRequest = { menuExpanded = false }
                                ) {
                                    com.kiyori.ui.components.KiyoriMenuItem(
                                        text = { Text(stringResource(R.string.repo_bookmark_delete)) },
                                        destructive = true,
                                        onClick = {
                                            menuExpanded = false
                                            bookmarkToRemove = bookmark
                                            operationError = null
                                        }
                                    )
                                }
                            }
                        }

                        if (!isManageMode) item {
                            QuickPathChip(
                                entry = QuickPathEntry(name = "+", path = "", icon = Icons.Outlined.Add),
                                isActive = false,
                                onClick = { addSafLauncher.launch(null) }
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            }

            // 文件列表（接入通用右侧快速滚动拉链）
            if (isLoading) {
                Box(
                        modifier = Modifier.fillMaxSize().weight(1f),
                        contentAlignment = Alignment.Center
                ) { CircularProgressIndicator() }
            } else {
                val filteredList = remember(fileList, showHiddenFiles, searchQuery) {
                    val base = if (showHiddenFiles) fileList else fileList.filter { !it.name.startsWith(".") }
                    val q = searchQuery.trim()
                    if (q.isEmpty()) base else base.filter { it.name.contains(q, ignoreCase = true) }
                }
                val sortedList = remember(filteredList, sortMode) { getSortedFileList(filteredList, sortMode) }

                Box(modifier = Modifier.fillMaxSize().weight(1f)) {
                    LazyColumn(
                        state = fileListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val canGoUp = if (isSafEnv) parentPath(currentPath) != null else File(currentPath).parent != null
                        if (canGoUp && searchQuery.isBlank()) {
                            item(key = "..") {
                                FileListItem(
                                    name = "..",
                                    icon = Icons.Default.FolderOpen,
                                    isDirectory = true,
                                    onClick = {
                                        if (isSafEnv) {
                                            val p = parentPath(currentPath)
                                            if (p != null) loadDirectory(p)
                                        } else {
                                            File(currentPath).parent?.let { parentPath ->
                                                loadDirectory(parentPath)
                                            }
                                        }
                                    }
                                )
                            }
                        }

                        if (sortedList.isEmpty()) item(key = "empty") {
                            Box(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
                                KiyoriStateMessage(
                                    title = stringResource(R.string.file_manager_empty_folder),
                                    icon = Icons.Outlined.FolderOpen,
                                )
                            }
                        }
                        items(sortedList, key = { it.name }) { item ->
                            FileListItem(
                                name = item.name,
                                icon = if (item.isDirectory) Icons.Default.Folder else getFileIcon(item.name),
                                isDirectory = item.isDirectory,
                                trailingMeta = if (item.isDirectory) null else formatSize(item.size),
                                subtitleMeta = item.lastModified.takeIf { it.isNotBlank() }?.let { formatLastModified(it) },
                                onClick = {
                                    if (item.isDirectory) {
                                        val newPath =
                                            if (isSafEnv) joinPath(currentPath, item.name)
                                            else File(currentPath, item.name).path
                                        loadDirectory(newPath)
                                    } else {
                                        val filePath =
                                            if (isSafEnv) joinPath(currentPath, item.name)
                                            else File(currentPath, item.name).path
                                        openFile(filePath)
                                    }
                                },
                                onLongPress = {
                                    if (!isLoading && item.name != "." && item.name != "..") {
                                        contextMenuExpandedFor = item
                                    }
                                },
                                onMoreClick = if (!isLoading && item.name != "." && item.name != "..") {
                                    { contextMenuExpandedFor = item }
                                } else null,
                            )
                        }
                    }
                    KiyoriLazyListScrollHandle(
                        listState = fileListState,
                        modifier = Modifier.fillMaxSize().padding(vertical = 8.dp),
                    )
                }
            }

            // 底部固定操作栏（含当前路径摘要、新建文件夹与绑定当前目录主操作）
            if (onBindWorkspace != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (applySystemBarInsets) Modifier.navigationBarsPadding() else Modifier),
                    ) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Text(
                            text = currentPath,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = 8.dp),
                        )
                        Row(
                                modifier =
                                        Modifier.fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                enabled = !isLoading && !isBinding,
                                onClick = { showCreateFileDialog = true },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CreateNewFolder,
                                    contentDescription = stringResource(R.string.file_manager_create_folder),
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.file_manager_create_folder))
                            }
                            Button(
                                modifier = Modifier.weight(1f),
                                enabled = hasReadableDirectory && !isLoading && !isBinding,
                                onClick = {
                                    val path = currentPath
                                    val env = currentEnvironment
                                    isBinding = true
                                    isLoading = true
                                    operationError = null
                                    coroutineScope.launch {
                                        try { onBindWorkspace(path, env) }
                                        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                                        catch (error: Exception) { operationError = error.message ?: observableResources.getString(R.string.workspace_binding_failed) }
                                        finally { isBinding = false; isLoading = false }
                                    }
                                }
                            ) {
                                Icon(
                                        Icons.Default.Link,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(if (isBinding) R.string.workspace_binding_saving else R.string.file_manager_bind_current_folder))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 快速路径芯片组件 */
@Composable
private fun QuickPathChip(
    entry: QuickPathEntry,
    isActive: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = isActive,
        onClick = onClick,
        modifier = Modifier.height(36.dp),
        label = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                KiyoriFolderIcon(
                    imageVector = entry.icon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                if (entry.name.isNotBlank() && entry.name != "+") {
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = isActive,
            borderColor = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        )
    )
}

@Composable
private fun QuickPathChipWithLongPress(
    entry: QuickPathEntry,
    isActive: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit
) {
    var suppressClickOnce by remember(entry.name, entry.path) { mutableStateOf(false) }
    Box(
        modifier = Modifier.pointerInput(onLongPress) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                val longPressed = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    waitForUpOrCancellation()
                    false
                } ?: true

                if (longPressed) {
                    suppressClickOnce = true
                    onLongPress()
                    waitForUpOrCancellation()
                }
            }
        }
    ) {
        QuickPathChip(
            entry = entry,
            isActive = isActive,
            onClick = {
                if (suppressClickOnce) {
                    suppressClickOnce = false
                    return@QuickPathChip
                }
                onClick()
            }
        )
    }
}

private fun fileSemanticTone(name: String, isDirectory: Boolean): KiyoriSemanticTone {
    if (isDirectory) return KiyoriSemanticTone.BLUE
    val lower = name.lowercase(Locale.ROOT)
    return when {
        lower.endsWith(".kt") || lower.endsWith(".java") || lower.endsWith(".ts") ||
            lower.endsWith(".tsx") || lower.endsWith(".js") || lower.endsWith(".py") ||
            lower.endsWith(".rs") || lower.endsWith(".go") || lower.endsWith(".html") -> KiyoriSemanticTone.CYAN
        lower.endsWith(".json") || lower.endsWith(".yaml") || lower.endsWith(".yml") ||
            lower.endsWith(".toml") || lower.endsWith(".xml") || lower.endsWith(".gradle") -> KiyoriSemanticTone.ORANGE
        lower.endsWith(".md") || lower.endsWith(".txt") -> KiyoriSemanticTone.GREEN
        lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
            lower.endsWith(".webp") || lower.endsWith(".gif") -> KiyoriSemanticTone.PURPLE
        else -> KiyoriSemanticTone.BLUE
    }
}

/** 精修文件列表项：语义图标徽标 + 元信息副行 + 显式操作入口（同时兼容长按） */
@Composable
private fun FileListItem(
        name: String,
        icon: androidx.compose.ui.graphics.vector.ImageVector,
        isDirectory: Boolean,
        trailingMeta: String? = null,
        subtitleMeta: String? = null,
        onClick: () -> Unit,
        onLongPress: (() -> Unit)? = null,
        onMoreClick: (() -> Unit)? = null,
) {
    val tone = remember(name, isDirectory) { fileSemanticTone(name, isDirectory) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.control)
            .pointerInput(onClick, onLongPress) {
                detectTapGestures(
                    onTap = { onClick() },
                    onLongPress = { onLongPress?.invoke() }
                )
            },
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(start = 10.dp, end = if (onMoreClick != null) 4.dp else 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = icon,
                tone = tone,
                contentDescription = null,
                containerSize = 34.dp,
                iconSize = 18.dp,
                shape = KiyoriUiShapes.small,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isDirectory) FontWeight.Medium else FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val metaText = listOfNotNull(trailingMeta, subtitleMeta).joinToString(" · ")
                if (metaText.isNotEmpty()) {
                    Text(
                        text = metaText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (onMoreClick != null) {
                IconButton(
                    onClick = onMoreClick,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = stringResource(R.string.more),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

private fun formatSize(size: Long): String {
    return when {
        size < 1024 -> "$size B"
        size < 1024 * 1024 -> "%.1f KB".format(size / 1024.0)
        else -> "%.1f MB".format(size / (1024.0 * 1024.0))
    }
}

@SuppressLint("SimpleDateFormat")
private fun formatLastModified(dateString: String): String {
    return try {
        val inputFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'", Locale.getDefault())
        inputFormat.timeZone = TimeZone.getTimeZone("UTC")
        val date = inputFormat.parse(dateString)
        val outputFormat = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault())
        outputFormat.timeZone = TimeZone.getDefault()
        date?.let { outputFormat.format(it) } ?: dateString
    } catch (e: Exception) {
        dateString
    }
}

/** 根据文件名获取对应的图标 */
@Composable
fun getFileIcon(fileName: String) =
        when {
            fileName.endsWith(".html", true) || fileName.endsWith(".htm", true) ->
                    Icons.Default.Code
            fileName.endsWith(".css", true) -> Icons.Default.Brush
            fileName.endsWith(".js", true) -> Icons.Default.Code // 使用通用的代码图标替代Javascript
            fileName.endsWith(".json", true) -> Icons.Default.DataObject
            fileName.endsWith(".jpg", true) ||
                    fileName.endsWith(".png", true) ||
                    fileName.endsWith(".gif", true) ||
                    fileName.endsWith(".jpeg", true) -> Icons.Default.Image
            fileName.endsWith(".txt", true) -> Icons.AutoMirrored.Filled.TextSnippet
            fileName.endsWith(".md", true) -> Icons.AutoMirrored.Filled.Article
            else -> Icons.AutoMirrored.Filled.InsertDriveFile
        }

/**
 * 根据排序模式对文件列表进行排序
 * @param fileList 原始文件列表
 * @param sortMode 0=按名称, 1=按大小, 2=按修改时间
 */
private fun getSortedFileList(fileList: List<DirectoryEntry>, sortMode: Int): List<DirectoryEntry> {
    return when (sortMode) {
        0 -> fileList.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        1 -> fileList.sortedWith(compareBy({ !it.isDirectory }, { -it.size }))
        2 -> fileList.sortedWith(compareBy({ !it.isDirectory }, { -parseLastModified(it.lastModified) }))
        else -> fileList.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
    }
}

/**
 * 解析修改时间字符串为毫秒时间戳
 */
@SuppressLint("SimpleDateFormat")
private fun parseLastModified(dateString: String): Long {
    return try {
        val inputFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'", Locale.getDefault())
        inputFormat.timeZone = TimeZone.getTimeZone("UTC")
        inputFormat.parse(dateString)?.time ?: 0L
    } catch (e: Exception) {
        0L
    }
}
