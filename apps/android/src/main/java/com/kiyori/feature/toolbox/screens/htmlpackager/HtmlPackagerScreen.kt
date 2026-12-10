package com.kiyori.feature.toolbox.screens.htmlpackager

import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriConfirmDialog

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Web
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.chat.components.AndroidExportDialog
import com.kiyori.feature.chat.components.ExportCompleteDialog
import com.kiyori.feature.chat.components.ExportPlatformDialog
import com.kiyori.feature.chat.components.ExportProgressDialog
import com.kiyori.feature.chat.components.WindowsExportDialog
import com.kiyori.feature.chat.components.exportAndroidApp
import com.kiyori.feature.chat.components.exportWindowsApp
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.ui.components.KiyoriStatusBadge
import com.kiyori.ui.components.RegisterRouteBackGuard
import com.kiyori.ui.components.ToolboxForm
import com.kiyori.ui.components.ToolboxSection
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HtmlPackagerScreen(
    onGoBack: () -> Unit,
    windowsOnly: Boolean = false,
    initialSourceDir: File? = null,
    initialEntryFile: String? = null,
    initialAppName: String? = null,
) {
    val context = LocalContext.current
    val observableResources = LocalResources.current
    val coroutineScope = rememberCoroutineScope()
    val toolHandler = AIToolHandler.getInstance(context)

    var webProjectUri by remember { mutableStateOf<Uri?>(null) }
    var localSourceDir by remember(initialSourceDir) {
        mutableStateOf(initialSourceDir?.takeIf { it.isDirectory })
    }
    var folderName by remember(initialSourceDir, initialAppName) {
        mutableStateOf(
            initialAppName?.takeIf { it.isNotBlank() }
                ?: initialSourceDir?.name.orEmpty(),
        )
    }
    var loadingFolder by remember { mutableStateOf(false) }
    var folderError by remember { mutableStateOf<String?>(null) }
    var folderJob by remember { mutableStateOf<Job?>(null) }
    var folderGeneration by remember { mutableLongStateOf(0) }
    val active = com.kiyori.ui.components.LocalIsCurrentScreen.current
    var htmlFiles by remember { mutableStateOf<List<DocumentFile>>(emptyList()) }
    var localHtmlEntryNames by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedIndexFile by remember { mutableStateOf<DocumentFile?>(null) }
    var selectedLocalEntryName by remember(initialEntryFile) { mutableStateOf<String?>(initialEntryFile?.takeIf { it.isNotBlank() }) }
    var isIndexFileDropdownExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(localSourceDir) {
        val dir = localSourceDir ?: return@LaunchedEffect
        loadingFolder = true
        folderError = null
        try {
            val entries = withContext(Dispatchers.IO) {
                dir.listFiles().orEmpty()
                    .filter { it.isFile && it.extension.lowercase(java.util.Locale.ROOT) in setOf("html", "htm") }
                    .map { it.name }
                    .sortedBy { it.lowercase(java.util.Locale.ROOT) }
            }
            localHtmlEntryNames = entries
            selectedLocalEntryName = when {
                !initialEntryFile.isNullOrBlank() && entries.any { it.equals(initialEntryFile, ignoreCase = true) } ->
                    entries.first { it.equals(initialEntryFile, ignoreCase = true) }
                entries.any { it.equals("index.html", ignoreCase = true) } ->
                    entries.first { it.equals("index.html", ignoreCase = true) }
                else -> entries.firstOrNull()
            }
            if (entries.isEmpty()) folderError = "当前项目目录中没有可用的 HTML / HTM 入口文件，可重新选择目录。"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            com.kiyori.platform.util.AppLogger.e("HtmlPackager", "Unable to scan handed-off project directory", failure)
            folderError = "无法读取当前项目目录，请重新选择本地目录。"
        } finally {
            loadingFolder = false
        }
    }

    var showExportPlatformDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showWindowsExportDialog by remember { mutableStateOf(false) }
    var showProgressDialog by remember { mutableStateOf(false) }
    var showCompleteDialog by remember { mutableStateOf(false) }

    var exportProgress by remember { mutableFloatStateOf(0f) }
    var exportStatus by remember { mutableStateOf("") }
    var exportResult by remember { mutableStateOf<Result<String>?>(null) }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    var confirmLeave by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    fun allowRouteBack(): Boolean = when {
        leaving -> false
        exportJob != null -> { confirmLeave = true; false }
        showCompleteDialog -> { showCompleteDialog = false; false }
        showExportDialog -> { showExportDialog = false; false }
        showWindowsExportDialog -> { showWindowsExportDialog = false; false }
        showExportPlatformDialog -> { showExportPlatformDialog = false; false }
        isIndexFileDropdownExpanded -> { isIndexFileDropdownExpanded = false; false }
        else -> true
    }
    RegisterRouteBackGuard { allowRouteBack() }
    BackHandler(active && (exportJob != null || leaving || showCompleteDialog || showExportDialog ||
        showWindowsExportDialog || showExportPlatformDialog || isIndexFileDropdownExpanded)) { allowRouteBack() }
    LaunchedEffect(active) { if (!active) {
        folderGeneration++
        folderJob?.cancel()
        loadingFolder = false
        isIndexFileDropdownExpanded = false
        confirmLeave = false
        exportJob?.cancel()
    } }
    LaunchedEffect(leaving, exportJob) { if (leaving && exportJob == null) { leaving = false; onGoBack() } }
    DisposableEffect(Unit) { onDispose { exportJob?.cancel() } }

    fun startExport(export: suspend (File) -> Unit) {
        if (exportJob != null) return
        val sourceUri = webProjectUri
        val handedOffDir = localSourceDir
        val entryName = when {
            sourceUri != null -> selectedIndexFile?.name
            handedOffDir != null -> selectedLocalEntryName
            else -> null
        } ?: return
        showProgressDialog = true
        exportProgress = 0f
        exportStatus = observableResources.getString(R.string.export_copy_web_content)
        exportResult = null
        exportJob = coroutineScope.launch {
            val owner = currentCoroutineContext()[Job]
            var temporary: File? = null
            try {
                val directory = withContext(Dispatchers.IO) {
                    val target = File(context.cacheDir, "html_packager_${java.util.UUID.randomUUID()}")
                    temporary = target
                    check(target.mkdirs()) { "Unable to create HTML export directory" }
                    if (sourceUri != null) {
                        val sourceDocumentUri = DocumentsContract.buildDocumentUriUsingTree(sourceUri, DocumentsContract.getTreeDocumentId(sourceUri))
                        copyDocumentTreeTo(context, sourceDocumentUri, target)
                    } else if (handedOffDir != null) {
                        copyLocalDirectoryForExport(handedOffDir, target)
                    } else {
                        error("No export source directory selected")
                    }
                    prepareHtmlProjectEntry(target, entryName)
                    target
                }
                export(directory)
            } catch (cancelled: CancellationException) { showProgressDialog = false; throw cancelled }
            catch (error: Exception) {
                exportResult = Result.failure(error)
                showProgressDialog = false
                showCompleteDialog = true
            } finally {
                withContext(NonCancellable + Dispatchers.IO) {
                    temporary?.let { if (it.exists() && !it.deleteRecursively()) com.kiyori.platform.util.AppLogger.w("HtmlPackager", "Unable to remove temporary export directory") }
                }
                if (exportJob === owner) exportJob = null
            }
        }.also { job ->
            // 若调度前即取消，协程正文的 finally 不会执行，仍需释放本页的任务占位。
            job.invokeOnCompletion { if (exportJob === job) { exportJob = null; showProgressDialog = false } }
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (active && uri != null && exportJob == null) {
            folderJob?.cancel()
            val generation = ++folderGeneration
            localSourceDir = null
            localHtmlEntryNames = emptyList()
            selectedLocalEntryName = null
            webProjectUri = uri
            htmlFiles = emptyList()
            selectedIndexFile = null
            folderError = null
            folderName = ""
            loadingFolder = true
            folderJob = coroutineScope.launch {
                try {
                    val (name, files) = withContext(Dispatchers.IO) {
                        val folder = DocumentFile.fromTreeUri(context, uri)
                        check(folder != null && folder.isDirectory) { "Selected directory is unavailable" }
                        folder.name.orEmpty() to folder.listFiles().filter {
                            it.isFile && it.name?.substringAfterLast('.')?.lowercase(java.util.Locale.ROOT) in setOf("html", "htm")
                        }.sortedBy { it.name.orEmpty().lowercase(java.util.Locale.ROOT) }
                    }
                    ensureActive()
                    folderName = name
                    htmlFiles = files
                    selectedIndexFile = files.find { it.name.equals("index.html", ignoreCase = true) } ?: files.firstOrNull()
                    if (files.isEmpty()) folderError = "目录中没有可用的 HTML / HTM 入口文件。"
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) {
                    com.kiyori.platform.util.AppLogger.e("HtmlPackager", "Unable to read selected project directory", failure)
                    folderError = "无法读取所选目录，请检查访问权限后重新选择。"
                } finally { if (folderGeneration == generation) loadingFolder = false }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ToolboxForm(Modifier.imePadding()) {
            // Step 1: Select Folder
            ToolboxSection("1 · 选择网页项目", Icons.Outlined.FolderOpen) {
                Text(
                    "把本地 HTML、样式、脚本和图片打包为独立应用。原目录保持不变，导出使用临时副本。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(
                    onClick = { folderPickerLauncher.launch(null) },
                    enabled = exportJob == null && !loadingFolder,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = KiyoriUiShapes.control,
                ) {
                    Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.htmlpackager_select_folder))
                }
                if (loadingFolder) LinearProgressIndicator(Modifier.fillMaxWidth())
                val hasSelectedProject = webProjectUri != null || localSourceDir != null
                val availableEntryCount = if (webProjectUri != null) htmlFiles.size else localHtmlEntryNames.size
                val activeEntryName = if (webProjectUri != null) selectedIndexFile?.name else selectedLocalEntryName
                if (hasSelectedProject && !loadingFolder) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.htmlpackager_selected, folderName),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (availableEntryCount > 0) {
                            KiyoriStatusBadge("$availableEntryCount 个入口")
                        }
                    }
                }
                folderError?.let { message ->
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ) {
                        Text(message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth().padding(10.dp))
                    }
                }
            }

            // Step 2: Select Index File
            val availableEntryCount = if (webProjectUri != null) htmlFiles.size else localHtmlEntryNames.size
            val activeEntryName = if (webProjectUri != null) selectedIndexFile?.name else selectedLocalEntryName
            ToolboxSection("2 · 设置启动页面", Icons.Outlined.Web) {
                Text(
                    "找到 $availableEntryCount 个 HTML / HTM 入口。请选择项目根目录；相对资源将一并复制。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ExposedDropdownMenuBox(
                    expanded = isIndexFileDropdownExpanded,
                    onExpandedChange = {
                        if (exportJob == null && !loadingFolder && availableEntryCount > 0) {
                            isIndexFileDropdownExpanded = !isIndexFileDropdownExpanded
                        }
                    },
                ) {
                    KiyoriCompactTextField(
                        value = activeEntryName ?: "",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.htmlpackager_main_html)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = isIndexFileDropdownExpanded) },
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                        enabled = (webProjectUri != null || localSourceDir != null) && availableEntryCount > 0 && exportJob == null && !loadingFolder,
                    )
                    ExposedDropdownMenu(
                        expanded = isIndexFileDropdownExpanded,
                        onDismissRequest = { isIndexFileDropdownExpanded = false },
                    ) {
                        if (webProjectUri != null) {
                            htmlFiles.forEach { file ->
                                DropdownMenuItem(
                                    text = { Text(file.name ?: "") },
                                    onClick = {
                                        selectedIndexFile = file
                                        isIndexFileDropdownExpanded = false
                                    },
                                    trailingIcon = if (selectedIndexFile?.uri == file.uri) {
                                        { Icon(Icons.Outlined.Check, contentDescription = null) }
                                    } else null,
                                )
                            }
                        } else {
                            localHtmlEntryNames.forEach { entry ->
                                DropdownMenuItem(
                                    text = { Text(entry) },
                                    onClick = {
                                        selectedLocalEntryName = entry
                                        isIndexFileDropdownExpanded = false
                                    },
                                    trailingIcon = if (selectedLocalEntryName == entry) {
                                        { Icon(Icons.Outlined.Check, contentDescription = null) }
                                    } else null,
                                )
                            }
                        }
                    }
                }
            }

            // Step 3: Package
            ToolboxSection("3 · 导出应用", Icons.Outlined.Build) {
                Text(
                    "选择平台后设置应用名称、图标与包名。在线字体、远程接口和外链仍需要网络；导出不会把远程资源下载到本地。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = { if (windowsOnly) showWindowsExportDialog = true else showExportPlatformDialog = true },
                    enabled = activeEntryName != null && exportJob == null && !loadingFolder && folderError == null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = KiyoriUiShapes.control,
                ) {
                    Icon(Icons.Outlined.Build, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.htmlpackager_generate_package), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }

    if (active && confirmLeave) KiyoriConfirmDialog(
        title = "取消本次导出？",
        message = "等待任务取消并清理临时副本后返回。原项目文件不会被修改。",
        confirmText = "取消导出并返回",
        dismissText = "继续导出",
        destructive = true,
        onConfirm = { confirmLeave = false; leaving = true; exportJob?.cancel() },
        onDismiss = { confirmLeave = false },
    )

    if (active && showExportPlatformDialog) {
        ExportPlatformDialog(
            onDismiss = { showExportPlatformDialog = false },
            onSelectAndroid = {
                showExportPlatformDialog = false
                showExportDialog = true
            },
            onSelectWindows = {
                showExportPlatformDialog = false
                showWindowsExportDialog = true
            }
        )
    }

    val sourceKey = webProjectUri?.toString() ?: localSourceDir?.absolutePath.orEmpty()
    val hasValidEntry = (webProjectUri != null && selectedIndexFile != null) ||
        (localSourceDir != null && selectedLocalEntryName != null)
    val workDirForDialog = remember(sourceKey) {
        context.cacheDir.resolve("html_export_${java.util.UUID.nameUUIDFromBytes(sourceKey.toByteArray())}")
    }
    if (active && showExportDialog && hasValidEntry) {
        AndroidExportDialog(
            workDir = workDirForDialog,
            onDismiss = { showExportDialog = false },
            onExport = { packageName, appName, iconUri, versionName, versionCode ->
                showExportDialog = false
                startExport { directory ->
                    exportAndroidApp(context, packageName, appName, versionName, versionCode, iconUri, directory,
                        onProgress = { progress, status -> exportProgress = progress; exportStatus = status },
                        onComplete = { success, path, error ->
                            exportResult = if (success && path != null) Result.success(path) else Result.failure(IOException(error))
                            showProgressDialog = false
                            showCompleteDialog = true
                        })
                }
            }
        )
    }
    if (active && showWindowsExportDialog && hasValidEntry) {
        WindowsExportDialog(
            workDir = workDirForDialog,
            onDismiss = { showWindowsExportDialog = false },
            onExport = { appName, iconUri ->
                showWindowsExportDialog = false
                startExport { directory ->
                    exportWindowsApp(context, appName, iconUri, directory,
                        onProgress = { progress, status -> exportProgress = progress; exportStatus = status },
                        onComplete = { success, path, error ->
                            exportResult = if (success && path != null) Result.success(path) else Result.failure(IOException(error))
                            showProgressDialog = false
                            showCompleteDialog = true
                        })
                }
            }
        )
    }

    if (active && showProgressDialog) {
        ExportProgressDialog(
            progress = exportProgress,
            status = exportStatus,
            onCancel = { exportJob?.cancel(); showProgressDialog = false }
        )
    }

    if (active && showCompleteDialog) {
        val result = exportResult
        ExportCompleteDialog(
            success = result?.isSuccess ?: false,
            filePath = result?.getOrNull(),
            errorMessage = result?.exceptionOrNull()?.message,
            onDismiss = { showCompleteDialog = false },
            onOpenFile = { filePath ->
                val openFileTool = AITool(
                    name = "open_file",
                    parameters = listOf(ToolParameter("path", filePath))
                )
                toolHandler.executeTool(openFileTool)
            }
        )
    }
}

/** 仅复制本地目录内的真实文件（拒绝符号链接逃逸），保持原项目文件只读不变。 */
private suspend fun copyLocalDirectoryForExport(sourceDir: File, destDir: File) {
    val rootCanonical = sourceDir.canonicalFile
    check(rootCanonical.isDirectory) { "Project directory is unavailable" }
    sourceDir.walkTopDown().forEach { file ->
        currentCoroutineContext().ensureActive()
        require(!java.nio.file.Files.isSymbolicLink(file.toPath())) { "Symbolic links are not supported for Windows export" }
        val canonical = file.canonicalFile
        require(canonical == rootCanonical || canonical.path.startsWith(rootCanonical.path + File.separator)) {
            "Path escapes project directory"
        }
        val relative = file.relativeTo(sourceDir)
        if (relative.path.isEmpty()) return@forEach
        val target = File(destDir, relative.path)
        if (file.isDirectory) {
            check(target.isDirectory || target.mkdirs()) { "Unable to create export subdirectory" }
        } else {
            target.parentFile?.let { parent ->
                check(parent.isDirectory || parent.mkdirs()) { "Unable to create export parent directory" }
            }
            file.inputStream().use { input ->
                FileOutputStream(target).use { output -> input.copyTo(output) }
            }
        }
    }
}

/**
 * Recursively copies a directory from a Storage Access Framework (SAF) Uri to a local File directory.
 */
private suspend fun copyDocumentTreeTo(context: Context, sourceUri: Uri, destDir: File, ancestors: Set<String> = emptySet()) {
    currentCoroutineContext().ensureActive()
    val id = DocumentsContract.getDocumentId(sourceUri)
    check(id !in ancestors) { "The document provider returned a directory cycle" }
    check(destDir.isDirectory || destDir.mkdirs()) { "Unable to create export directory" }
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(sourceUri, id)
    val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
    val cursor = context.contentResolver.query(childrenUri, columns, null, null, null)
        ?: throw IOException("Unable to read the selected document directory")
    cursor.use {
        while (it.moveToNext()) {
            currentCoroutineContext().ensureActive()
            val childId = it.getString(0) ?: throw IOException("Document ID is missing")
            val name = it.getString(1) ?: throw IOException("Document name is missing")
            check(com.kiyori.feature.chat.webview.workspace.isWorkspaceEntryNameValid(name)) { "Invalid document name" }
            val childUri = DocumentsContract.buildDocumentUriUsingTree(sourceUri, childId)
            val target = File(destDir, name)
            check(!target.exists()) { "The document provider returned duplicate file names" }
            if (it.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                copyDocumentTreeTo(context, childUri, target, ancestors + id)
            } else {
                val input = context.contentResolver.openInputStream(childUri)
                    ?: throw IOException("Unable to read a selected document")
                input.use { stream ->
                    FileOutputStream(target).use { output ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = stream.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                }
            }
        }
    }
}
