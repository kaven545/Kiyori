package com.kiyori.feature.chat.webview.workspace

import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.EditLocationAlt
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Workspaces
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.ai.assistance.operit.ui.features.chat.webview.workspace.FileBrowser
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.chat.webview.createAndGetDefaultWorkspace
import com.kiyori.feature.chat.webview.createWorkspaceFromTemplate
import com.kiyori.feature.chat.webview.getWorkspacePath
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.storage.KiyoriArtifactStoragePolicy
import com.kiyori.platform.storage.WorkspaceEnvironment
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriScrollStateHandle
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class BrowserLaunchTarget(
    val initialPath: String,
    val environment: String?,
)

data class RecentWorkspaceSuggestion(
    val path: String,
    val environment: String?,
    val chatTitle: String,
)

private enum class WorkspaceEnvTab(val label: String, val tone: KiyoriSemanticTone) {
    ANDROID("Android 本地", KiyoriSemanticTone.GREEN),
    LINUX("Linux 终端", KiyoriSemanticTone.PURPLE),
    SAF("SAF 授权", KiyoriSemanticTone.CYAN),
}

private enum class TemplateCategory(val label: String) {
    ALL("全部"),
    GENERAL("通用与文档"),
    FRONTEND_MOBILE("前端与移动"),
    BACKEND_SCRIPT("后端与脚本"),
    TOOLPKG("ToolPkg 扩展"),
}

private data class BuiltInTemplateSpec(
    val projectType: String?,
    val category: TemplateCategory,
    val icon: ImageVector,
    val tone: KiyoriSemanticTone,
    val titleRes: Int,
    val descRes: Int,
)

private val BUILT_IN_TEMPLATES = listOf(
    BuiltInTemplateSpec("blank", TemplateCategory.GENERAL, Icons.Outlined.CreateNewFolder, KiyoriSemanticTone.BLUE, R.string.workspace_project_type_blank_title, R.string.workspace_project_type_blank_description),
    BuiltInTemplateSpec("office", TemplateCategory.GENERAL, Icons.Outlined.Description, KiyoriSemanticTone.GREEN, R.string.workspace_project_type_office_title, R.string.workspace_project_type_office_description),
    BuiltInTemplateSpec(null, TemplateCategory.FRONTEND_MOBILE, Icons.Outlined.Language, KiyoriSemanticTone.CYAN, R.string.workspace_project_type_web_title, R.string.workspace_project_type_web_description),
    BuiltInTemplateSpec("android", TemplateCategory.FRONTEND_MOBILE, Icons.Outlined.PhoneAndroid, KiyoriSemanticTone.GREEN, R.string.workspace_project_type_android_title, R.string.workspace_project_type_android_description),
    BuiltInTemplateSpec("python", TemplateCategory.BACKEND_SCRIPT, Icons.Outlined.Code, KiyoriSemanticTone.PURPLE, R.string.workspace_project_type_python_title, R.string.workspace_project_type_python_description),
    BuiltInTemplateSpec("node", TemplateCategory.BACKEND_SCRIPT, Icons.Outlined.Terminal, KiyoriSemanticTone.ORANGE, R.string.workspace_project_type_node_title, R.string.workspace_project_type_node_description),
    BuiltInTemplateSpec("typescript", TemplateCategory.BACKEND_SCRIPT, Icons.Outlined.Code, KiyoriSemanticTone.BLUE, R.string.workspace_project_type_typescript_title, R.string.workspace_project_type_typescript_description),
    BuiltInTemplateSpec("java", TemplateCategory.BACKEND_SCRIPT, Icons.Outlined.Settings, KiyoriSemanticTone.ORANGE, R.string.workspace_project_type_java_title, R.string.workspace_project_type_java_description),
    BuiltInTemplateSpec("go", TemplateCategory.BACKEND_SCRIPT, Icons.Outlined.Build, KiyoriSemanticTone.CYAN, R.string.workspace_project_type_go_title, R.string.workspace_project_type_go_description),
)

private fun inferEnvironmentForProjectFolder(path: String): String? =
    WorkspaceEnvironment.inferForPath(path)

/**
 * 现代化工作区配置页：
 * - 统一采用 KiyoriSettingsWorkspacePage 壳与顶栏返回/路径直达入口；
 * - 置顶展示当前对话历史目录或所属项目目录的一键绑定卡（含实时可用性状态）；
 * - 采用三段运行环境切换器（Android 本地 / Linux 终端 / SAF 授权目录），支持真实 OpenDocumentTree 授权；
 * - 支持复用最近对话绑定的工作区，以及带分类筛选与自定义目录名的模板新建抽屉。
 */
@Composable
fun WorkspaceSetup(
    chatId: String,
    isVisible: Boolean = true,
    systemBackEnabled: Boolean = true,
    workspaceRepository: ConversationWorkspaceRepository? = null,
    recentWorkspaces: List<RecentWorkspaceSuggestion> = emptyList(),
    onClose: () -> Unit = {},
    onBindWorkspace: suspend (String, String?) -> Unit,
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val apiPreferences = remember(context) { ApiPreferences.getInstance(context) }
    val safBookmarks by apiPreferences.safBookmarksFlow.collectAsState(initial = emptyList())

    val existingWorkspace = remember(chatId) { File(getWorkspacePath(context, chatId)) }
    val defaultVisibleRoot = remember(context) {
        runCatching { KiyoriArtifactStoragePolicy.androidAbsoluteRoot(context) }
            .getOrElse { File(context.filesDir, "workspace") }
    }
    val externalStorageRoot = remember {
        Environment.getExternalStorageDirectory()?.takeIf { it.exists() && it.isDirectory }
    }
    val downloadsDir = remember {
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            ?.takeIf { it.exists() && it.isDirectory }
    }
    val documentsDir = remember {
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
            ?.takeIf { it.exists() && it.isDirectory }
    }
    val defaultLinuxRoot = remember(context) {
        runCatching { KiyoriArtifactStoragePolicy.root(context, "linux") }.getOrDefault("/workspace")
    }

    var selectedEnvTab by remember(chatId) { mutableStateOf(WorkspaceEnvTab.ANDROID) }
    var browserTarget by remember(chatId) { mutableStateOf<BrowserLaunchTarget?>(null) }
    var showTemplateSheet by remember(chatId) { mutableStateOf(false) }
    var selectedTemplateCategory by remember(chatId) { mutableStateOf(TemplateCategory.ALL) }
    var customTemplateDirName by remember(chatId) { mutableStateOf("") }
    var showDirectPathDialog by remember(chatId) { mutableStateOf(false) }
    var directPathInput by remember(chatId) { mutableStateOf("") }
    var busyMessage by remember(chatId) { mutableStateOf<String?>(null) }
    var errorMessage by remember(chatId) { mutableStateOf<String?>(null) }

    // SAF 授权弹窗状态
    var pendingSafUri by remember { mutableStateOf<Uri?>(null) }
    var safNameInput by remember { mutableStateOf("") }
    var safNameError by remember { mutableStateOf<String?>(null) }
    var isSavingSaf by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val toolHandler = remember { AIToolHandler.getInstance(context) }
    val packageManager = remember { PackageManager.getInstance(context, toolHandler) }
    var toolPkgWorkspaceTemplates by remember {
        mutableStateOf<List<PackageManager.ToolPkgWorkspaceTemplate>>(emptyList())
    }

    val projectWithFolders by remember(chatId, workspaceRepository) {
        workspaceRepository?.projects?.observeProjectForChat(chatId) ?: flowOf(null)
    }.collectAsState(initial = null)

    LaunchedEffect(Unit) {
        toolPkgWorkspaceTemplates = packageManager.getToolPkgWorkspaceTemplates(context)
    }

    val persistedSafUris = remember(safBookmarks, isVisible) {
        runCatching {
            context.contentResolver.persistedUriPermissions
                .filter { it.isReadPermission }
                .map { it.uri.toString() }
                .toSet()
        }.getOrDefault(emptySet())
    }

    val isBusy = busyMessage != null

    fun suggestSafName(uri: Uri): String {
        val lastSeg = uri.lastPathSegment
            ?.substringAfterLast(':')
            ?.substringAfterLast('/')
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        val raw = lastSeg ?: uri.authority ?: "saf_folder"
        return raw.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9_\\-\u4e00-\u9fa5]+"), "_")
            .trim('_')
            .ifBlank { "saf_folder" }
            .take(32)
    }

    val addSafTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            try {
                context.contentResolver.takePersistableUriPermission(uri, flags)
            } catch (error: Exception) {
                KiyoriLogger.e("WorkspaceSetup", "Failed to persist SAF tree permission", error)
                errorMessage = localizedResources.getString(R.string.workspace_bookmark_permission_failed)
                return@rememberLauncherForActivityResult
            }
            pendingSafUri = uri
            safNameInput = suggestSafName(uri)
            safNameError = null
        }
    }

    fun createAndBind(create: () -> File) {
        if (isBusy) return
        errorMessage = null
        busyMessage = localizedResources.getString(R.string.workspace_template_importing)
        scope.launch {
            try {
                val directory = withContext(Dispatchers.IO) { create() }
                onBindWorkspace(directory.absolutePath, null)
                showTemplateSheet = false
                customTemplateDirName = ""
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                KiyoriLogger.e("WorkspaceSetup", "Failed to create workspace", error)
                errorMessage = error.message?.takeIf { it.isNotBlank() }
                    ?: localizedResources.getString(R.string.workspace_template_import_failed)
            } finally {
                busyMessage = null
            }
        }
    }

    fun bindDirect(path: String, env: String?) {
        if (isBusy) return
        errorMessage = null
        busyMessage = localizedResources.getString(R.string.workspace_binding_saving)
        scope.launch {
            try {
                onBindWorkspace(path, env)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                KiyoriLogger.e("WorkspaceSetup", "Failed to bind workspace directly", error)
                errorMessage = error.message?.takeIf { it.isNotBlank() }
                    ?: localizedResources.getString(R.string.workspace_binding_failed)
            } finally {
                busyMessage = null
            }
        }
    }

    fun bindBuiltInWorkspace(projectType: String?) {
        val dirName = customTemplateDirName.trim().takeIf { it.isNotEmpty() }
        createAndBind { createAndGetDefaultWorkspace(context, chatId, projectType, directoryName = dirName) }
    }

    fun importToolPkgWorkspaceTemplate(template: PackageManager.ToolPkgWorkspaceTemplate) {
        val dirName = customTemplateDirName.trim().takeIf { it.isNotEmpty() }
        createAndBind {
            createWorkspaceFromTemplate(context, chatId, directoryName = dirName) { directory ->
                packageManager.importToolPkgWorkspaceTemplate(
                    containerPackageName = template.containerPackageName,
                    templateId = template.templateId,
                    destinationDir = directory,
                ).getOrThrow()
            }
        }
    }

    val projectPaths = remember(projectWithFolders) {
        projectWithFolders?.folders?.map { it.path }.orEmpty()
    }

    // 子页返回优先：仅当前台可见且处于文件浏览器子页时拦截 Back 返回本页。
    BackHandler(enabled = isVisible && systemBackEnabled && browserTarget != null) {
        browserTarget = null
    }

    if (isVisible && browserTarget != null) {
        val target = browserTarget!!
        FileBrowser(
            initialPath = target.initialPath,
            environment = target.environment,
            projectFolderPaths = projectPaths,
            applySystemBarInsets = true,
            onBindWorkspace = { path, env -> onBindWorkspace(path, env) },
            onCancel = { browserTarget = null },
        )
    } else {
        KiyoriSettingsWorkspacePage(
            title = stringResource(R.string.setup_workspace),
            onBack = onClose,
            headerAction = {
                IconButton(
                    enabled = !isBusy,
                    onClick = {
                        directPathInput = ""
                        showDirectPathDialog = true
                    },
                ) {
                    Icon(
                        imageVector = Icons.Outlined.EditLocationAlt,
                        contentDescription = stringResource(R.string.workspace_browser_jump_path),
                        tint = LocalKiyoriSettingsColors.current.accent,
                    )
                }
            },
        ) { innerPadding ->
            val setupScrollState = rememberScrollState()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .wrapContentWidth()
                        .widthIn(max = 720.dp)
                        .fillMaxWidth()
                        .verticalScroll(setupScrollState)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (isBusy) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    errorMessage?.let { err ->
                        Surface(
                            shape = KiyoriUiShapes.control,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }

                    // 区块 1：快速继续（已存在的历史工作区 或 当前归属项目目录）
                    val boundProject = projectWithFolders
                    val hasExistingLegacy = existingWorkspace.isDirectory
                    val hasProjectFolders = boundProject != null && boundProject.folders.isNotEmpty()
                    if (hasExistingLegacy || hasProjectFolders) {
                        SetupSectionCard(
                            title = if (hasProjectFolders) {
                                stringResource(R.string.workspace_setup_project_folders_section)
                            } else {
                                "快速继续"
                            },
                            subtitle = boundProject?.project?.title,
                        ) {
                            var renderedCount = 0
                            if (hasExistingLegacy) {
                                QuickBindRow(
                                    title = stringResource(R.string.workspace_rebind_existing),
                                    path = existingWorkspace.absolutePath,
                                    envLabel = stringResource(R.string.workspace_env_android),
                                    envTone = KiyoriSemanticTone.GREEN,
                                    statusLabel = "就绪",
                                    statusTone = KiyoriSemanticTone.GREEN,
                                    icon = Icons.Outlined.Restore,
                                    enabled = !isBusy,
                                    onClick = { createAndBind { existingWorkspace } },
                                )
                                renderedCount++
                            }
                            boundProject?.folders?.forEach { folder ->
                                if (renderedCount > 0) SetupCardDivider()
                                val inferredEnv = remember(folder.path) { inferEnvironmentForProjectFolder(folder.path) }
                                val isLinux = inferredEnv == "linux"
                                val localReady = if (isLinux) true else remember(folder.path) {
                                    File(folder.path).let { it.exists() && it.isDirectory }
                                }
                                QuickBindRow(
                                    title = folder.path.substringAfterLast('/').ifBlank { folder.path },
                                    path = folder.path,
                                    envLabel = stringResource(
                                        if (isLinux) R.string.workspace_env_linux else R.string.workspace_env_android,
                                    ),
                                    envTone = if (isLinux) KiyoriSemanticTone.PURPLE else KiyoriSemanticTone.GREEN,
                                    statusLabel = if (isLinux) "终端路径" else if (localReady) "就绪" else "目录缺失",
                                    statusTone = if (localReady) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.ORANGE,
                                    icon = if (isLinux) Icons.Outlined.Terminal else Icons.Outlined.Folder,
                                    enabled = !isBusy,
                                    onClick = { bindDirect(folder.path, inferredEnv) },
                                )
                                renderedCount++
                            }
                        }
                    }

                    // 区块 2：运行环境分段选择（Android 本地 / Linux 终端 / SAF 授权）
                    SetupSectionCard(title = stringResource(R.string.workspace_setup_existing_section)) {
                        EnvironmentSegmentedControl(
                            selected = selectedEnvTab,
                            onSelect = { selectedEnvTab = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                        )
                        SetupCardDivider()
                        when (selectedEnvTab) {
                            WorkspaceEnvTab.ANDROID -> {
                                SetupEntryRow(
                                    icon = Icons.Outlined.Workspaces,
                                    tone = KiyoriSemanticTone.GREEN,
                                    title = "默认工作目录",
                                    description = defaultVisibleRoot.absolutePath,
                                    enabled = !isBusy,
                                    onClick = {
                                        val startDir = defaultVisibleRoot.takeIf { it.isDirectory || it.mkdirs() }
                                            ?.absolutePath
                                            ?: externalStorageRoot?.absolutePath
                                            ?: context.filesDir.absolutePath
                                        browserTarget = BrowserLaunchTarget(startDir, null)
                                    },
                                )
                                externalStorageRoot?.let { extRoot ->
                                    SetupCardDivider()
                                    SetupEntryRow(
                                        icon = Icons.Outlined.PhoneAndroid,
                                        tone = KiyoriSemanticTone.BLUE,
                                        title = stringResource(R.string.workspace_setup_android_title),
                                        description = extRoot.absolutePath,
                                        enabled = !isBusy,
                                        onClick = { browserTarget = BrowserLaunchTarget(extRoot.absolutePath, null) },
                                    )
                                }
                                downloadsDir?.let { dlDir ->
                                    SetupCardDivider()
                                    SetupEntryRow(
                                        icon = Icons.Outlined.Download,
                                        tone = KiyoriSemanticTone.CYAN,
                                        title = "Download 下载目录",
                                        description = dlDir.absolutePath,
                                        enabled = !isBusy,
                                        onClick = { browserTarget = BrowserLaunchTarget(dlDir.absolutePath, null) },
                                    )
                                }
                                documentsDir?.let { docDir ->
                                    SetupCardDivider()
                                    SetupEntryRow(
                                        icon = Icons.Outlined.Description,
                                        tone = KiyoriSemanticTone.ORANGE,
                                        title = "Documents 文档目录",
                                        description = docDir.absolutePath,
                                        enabled = !isBusy,
                                        onClick = { browserTarget = BrowserLaunchTarget(docDir.absolutePath, null) },
                                    )
                                }
                            }

                            WorkspaceEnvTab.LINUX -> {
                                SetupEntryRow(
                                    icon = Icons.Outlined.Terminal,
                                    tone = KiyoriSemanticTone.PURPLE,
                                    title = "默认终端工作区 ($defaultLinuxRoot)",
                                    description = "浏览 Linux 终端默认项目目录",
                                    enabled = !isBusy,
                                    onClick = { browserTarget = BrowserLaunchTarget(defaultLinuxRoot, "linux") },
                                )
                                SetupCardDivider()
                                SetupEntryRow(
                                    icon = Icons.Outlined.FolderOpen,
                                    tone = KiyoriSemanticTone.BLUE,
                                    title = "终端主目录 (/root)",
                                    description = "查看 /root 下的脚本、配置与仓库",
                                    enabled = !isBusy,
                                    onClick = { browserTarget = BrowserLaunchTarget("/root", "linux") },
                                )
                                SetupCardDivider()
                                SetupEntryRow(
                                    icon = Icons.Outlined.Folder,
                                    tone = KiyoriSemanticTone.CYAN,
                                    title = "终端根目录 (/)",
                                    description = "从 Linux 根目录逐级选择",
                                    enabled = !isBusy,
                                    onClick = { browserTarget = BrowserLaunchTarget("/", "linux") },
                                )
                            }

                            WorkspaceEnvTab.SAF -> {
                                if (safBookmarks.isEmpty()) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = "尚未授权系统目录",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = "通过 Android 存储访问框架（SAF）安全授权外部目录、SD 卡或云盘文档树，授权后自动持久化。",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    SetupCardDivider()
                                } else {
                                    safBookmarks.forEachIndexed { idx, bookmark ->
                                        if (idx > 0) SetupCardDivider()
                                        val isPermissionActive = bookmark.uri in persistedSafUris
                                        QuickBindRow(
                                            title = bookmark.name,
                                            path = "repo:${bookmark.name}",
                                            envLabel = "SAF",
                                            envTone = KiyoriSemanticTone.CYAN,
                                            statusLabel = if (isPermissionActive) "已授权" else "权限失效",
                                            statusTone = if (isPermissionActive) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.ORANGE,
                                            icon = Icons.Outlined.CloudQueue,
                                            enabled = !isBusy,
                                            onClick = {
                                                if (isPermissionActive) {
                                                    browserTarget = BrowserLaunchTarget("/", "repo:${bookmark.name}")
                                                } else {
                                                    addSafTreeLauncher.launch(null)
                                                }
                                            },
                                        )
                                    }
                                    SetupCardDivider()
                                }
                                SetupEntryRow(
                                    icon = Icons.Outlined.Add,
                                    tone = KiyoriSemanticTone.CYAN,
                                    title = "新增系统目录授权",
                                    description = "调用系统目录选择器并持久保存 SAF 书签",
                                    enabled = !isBusy,
                                    onClick = { addSafTreeLauncher.launch(null) },
                                )
                            }
                        }
                    }

                    // 区块 3：最近使用工作区（直接投影现有对话的最近绑定，零冗余存储）
                    if (recentWorkspaces.isNotEmpty()) {
                        SetupSectionCard(title = "最近使用的工作区") {
                            recentWorkspaces.forEachIndexed { index, item ->
                                if (index > 0) SetupCardDivider()
                                val envNorm = WorkspaceEnvironment.normalize(item.environment)
                                val isSaf = envNorm?.startsWith("repo:", ignoreCase = true) == true
                                val isLinux = envNorm.equals("linux", ignoreCase = true)
                                val envLabel = when {
                                    isSaf -> envNorm.removePrefix("repo:")
                                    isLinux -> stringResource(R.string.workspace_env_linux)
                                    else -> stringResource(R.string.workspace_env_android)
                                }
                                val envTone = when {
                                    isSaf -> KiyoriSemanticTone.CYAN
                                    isLinux -> KiyoriSemanticTone.PURPLE
                                    else -> KiyoriSemanticTone.GREEN
                                }
                                QuickBindRow(
                                    title = item.path.substringAfterLast('/').ifBlank { item.chatTitle.ifBlank { item.path } },
                                    path = item.path,
                                    envLabel = envLabel,
                                    envTone = envTone,
                                    statusLabel = null,
                                    statusTone = envTone,
                                    icon = Icons.Outlined.History,
                                    enabled = !isBusy,
                                    onClick = { bindDirect(item.path, envNorm) },
                                )
                            }
                        }
                    }

                    // 区块 4：从模板新建工作区
                    SetupSectionCard(title = stringResource(R.string.workspace_setup_create_section)) {
                        SetupEntryRow(
                            icon = Icons.Outlined.CreateNewFolder,
                            tone = KiyoriSemanticTone.ORANGE,
                            title = stringResource(R.string.create_default_workspace),
                            description = "在 ${defaultVisibleRoot.absolutePath} 创建新项目并写入配置",
                            enabled = !isBusy,
                            onClick = {
                                errorMessage = null
                                showTemplateSheet = true
                            },
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
                KiyoriScrollStateHandle(
                    scrollState = setupScrollState,
                    modifier = Modifier.fillMaxSize().padding(vertical = 8.dp),
                )
            }
        }

        // SAF 书签命名弹窗
        if (isVisible && pendingSafUri != null) {
            KiyoriAlertDialog(
                onDismissRequest = {
                    if (!isSavingSaf) {
                        pendingSafUri = null
                        safNameError = null
                    }
                },
                title = { Text(stringResource(R.string.repo_bookmark_name)) },
                text = {
                    KiyoriOutlinedTextField(
                        value = safNameInput,
                        enabled = !isSavingSaf,
                        onValueChange = {
                            safNameInput = it
                            safNameError = null
                        },
                        label = { Text(stringResource(R.string.repo_bookmark_name_label)) },
                        singleLine = true,
                        isError = safNameError != null,
                        supportingText = safNameError?.let { msg -> { Text(msg) } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = {
                    Button(
                        enabled = !isSavingSaf,
                        onClick = {
                            val uri = pendingSafUri ?: return@Button
                            val trimmed = safNameInput.trim()
                            if (trimmed.isEmpty()) {
                                safNameError = localizedResources.getString(R.string.repo_bookmark_name_empty)
                                return@Button
                            }
                            if (safBookmarks.any { it.uri != uri.toString() && it.name.equals(trimmed, ignoreCase = true) }) {
                                safNameError = localizedResources.getString(R.string.repo_bookmark_name_exists)
                                return@Button
                            }
                            isSavingSaf = true
                            scope.launch {
                                try {
                                    apiPreferences.addSafBookmark(uri.toString(), trimmed)
                                    pendingSafUri = null
                                    safNameError = null
                                    browserTarget = BrowserLaunchTarget("/", "repo:$trimmed")
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (error: Exception) {
                                    KiyoriLogger.e("WorkspaceSetup", "Failed to save SAF bookmark", error)
                                    safNameError = localizedResources.getString(R.string.file_manager_operation_failed)
                                } finally {
                                    isSavingSaf = false
                                }
                            }
                        },
                    ) {
                        Text(stringResource(android.R.string.ok))
                    }
                },
                dismissButton = {
                    TextButton(
                        enabled = !isSavingSaf,
                        onClick = {
                            pendingSafUri = null
                            safNameError = null
                        },
                    ) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }

        // 路径直达弹窗
        if (isVisible && showDirectPathDialog) {
            val trimmedPath = directPathInput.trim()
            val inferredEnv = remember(trimmedPath) { inferEnvironmentForProjectFolder(trimmedPath) }
            KiyoriAlertDialog(
                onDismissRequest = { showDirectPathDialog = false },
                title = { Text(stringResource(R.string.workspace_browser_jump_path)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        KiyoriOutlinedTextField(
                            value = directPathInput,
                            onValueChange = { directPathInput = it },
                            label = { Text(stringResource(R.string.workspace_browser_jump_path_hint)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (trimmedPath.startsWith("/")) {
                            val envLabel = if (inferredEnv == "linux") {
                                stringResource(R.string.workspace_env_linux)
                            } else {
                                stringResource(R.string.workspace_env_android)
                            }
                            Text(
                                text = "将按 $envLabel 环境直接绑定该路径",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        enabled = trimmedPath.startsWith("/") && !isBusy,
                        onClick = {
                            showDirectPathDialog = false
                            bindDirect(trimmedPath, inferredEnv)
                        },
                    ) {
                        Text(stringResource(R.string.file_manager_bind_current_folder))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDirectPathDialog = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }

        // 从模板新建抽屉（含自定义目录名与分类筛选）
        if (isVisible && showTemplateSheet) {
            KiyoriModalBottomDrawer(
                onDismissRequest = { if (!isBusy) showTemplateSheet = false },
                confirmDismiss = { !isBusy },
            ) { dismissDrawer ->
                KiyoriDrawerScaffold(
                    title = stringResource(R.string.workspace_setup_template_sheet_title),
                    onClose = dismissDrawer,
                    compact = true,
                    showScrollHandle = true,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (isBusy) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text(
                                    text = busyMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        errorMessage?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }

                        KiyoriOutlinedTextField(
                            value = customTemplateDirName,
                            onValueChange = { customTemplateDirName = it },
                            enabled = !isBusy,
                            singleLine = true,
                            label = { Text("自定义目录名（可选）") },
                            placeholder = { Text("留空则按模板与对话 ID 自动命名") },
                            modifier = Modifier.fillMaxWidth(),
                        )

                        val availableCategories = remember(toolPkgWorkspaceTemplates) {
                            buildList {
                                add(TemplateCategory.ALL)
                                add(TemplateCategory.GENERAL)
                                add(TemplateCategory.FRONTEND_MOBILE)
                                add(TemplateCategory.BACKEND_SCRIPT)
                                if (toolPkgWorkspaceTemplates.isNotEmpty()) add(TemplateCategory.TOOLPKG)
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            availableCategories.forEach { cat ->
                                com.kiyori.ui.components.KiyoriCapsuleChip(
                                    label = cat.label,
                                    selected = selectedTemplateCategory == cat,
                                    onClick = { selectedTemplateCategory = cat },
                                )
                            }
                        }

                        if (existingWorkspace.isDirectory && selectedTemplateCategory == TemplateCategory.ALL) {
                            OutlinedButton(
                                enabled = !isBusy,
                                onClick = { createAndBind { existingWorkspace } },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.workspace_rebind_existing))
                            }
                        }

                        val filteredBuiltIn = remember(selectedTemplateCategory) {
                            when (selectedTemplateCategory) {
                                TemplateCategory.ALL -> BUILT_IN_TEMPLATES
                                TemplateCategory.TOOLPKG -> emptyList()
                                else -> BUILT_IN_TEMPLATES.filter { it.category == selectedTemplateCategory }
                            }
                        }

                        filteredBuiltIn.forEach { spec ->
                            TemplateChoiceRow(
                                icon = spec.icon,
                                tone = spec.tone,
                                title = stringResource(spec.titleRes),
                                description = stringResource(spec.descRes),
                                enabled = !isBusy,
                                onClick = { bindBuiltInWorkspace(spec.projectType) },
                            )
                        }

                        val showToolPkg = toolPkgWorkspaceTemplates.isNotEmpty() &&
                            (selectedTemplateCategory == TemplateCategory.ALL || selectedTemplateCategory == TemplateCategory.TOOLPKG)
                        if (showToolPkg) {
                            Text(
                                text = stringResource(R.string.workspace_project_type_toolpkg_section),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            toolPkgWorkspaceTemplates.forEach { template ->
                                TemplateChoiceRow(
                                    icon = Icons.Outlined.Extension,
                                    tone = KiyoriSemanticTone.PINK,
                                    title = template.displayName,
                                    description = buildString {
                                        append(template.containerPackageName)
                                        if (template.description.isNotBlank()) {
                                            append(" · ")
                                            append(template.description)
                                        }
                                    },
                                    enabled = !isBusy,
                                    onClick = { importToolPkgWorkspaceTemplate(template) },
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun EnvironmentSegmentedControl(
    selected: WorkspaceEnvTab,
    onSelect: (WorkspaceEnvTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.control,
        color = colors.pageBackground,
        border = BorderStroke(0.6.dp, colors.divider),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            WorkspaceEnvTab.entries.forEach { tab ->
                val isSelected = tab == selected
                val toneColors = tab.tone.resolveColors()
                Surface(
                    onClick = { onSelect(tab) },
                    modifier = Modifier.weight(1f),
                    shape = KiyoriUiShapes.small,
                    color = if (isSelected) toneColors.container else colors.pageBackground.copy(alpha = 0f),
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isSelected) toneColors.icon else colors.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickBindRow(
    title: String,
    path: String,
    envLabel: String,
    envTone: KiyoriSemanticTone,
    statusLabel: String?,
    statusTone: KiyoriSemanticTone,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        KiyoriSemanticIconBadge(
            imageVector = icon,
            tone = envTone,
            contentDescription = null,
            containerSize = 36.dp,
            iconSize = 18.dp,
            shape = KiyoriUiShapes.small,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!statusLabel.isNullOrBlank()) {
                    val sc = statusTone.resolveColors()
                    Surface(shape = CircleShape, color = sc.container) {
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = sc.icon,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(
                text = path,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val tc = envTone.resolveColors()
        Surface(shape = CircleShape, color = tc.container) {
            Text(
                text = envLabel,
                style = MaterialTheme.typography.labelSmall,
                color = tc.icon,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.mutedIcon,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun SetupCardDivider() {
    HorizontalDivider(
        color = LocalKiyoriSettingsColors.current.divider,
        thickness = 0.6.dp,
        modifier = Modifier.padding(start = 14.dp),
    )
}

@Composable
private fun SetupSectionCard(
    title: String,
    subtitle: String? = null,
    content: @Composable () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.accent,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = KiyoriUiShapes.card,
            color = colors.cardBackground,
            border = BorderStroke(0.6.dp, colors.divider),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
private fun SetupEntryRow(
    icon: ImageVector,
    tone: KiyoriSemanticTone,
    title: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        KiyoriSemanticIconBadge(
            imageVector = icon,
            tone = tone,
            contentDescription = null,
            containerSize = 36.dp,
            iconSize = 19.dp,
            shape = KiyoriUiShapes.small,
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = colors.primaryText,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.mutedIcon,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun TemplateChoiceRow(
    icon: ImageVector,
    tone: KiyoriSemanticTone,
    title: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = icon,
                tone = tone,
                contentDescription = null,
                containerSize = 36.dp,
                iconSize = 18.dp,
                shape = KiyoriUiShapes.small,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
