package com.kiyori.feature.chat.webview.workspace

import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Workspaces
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.ai.assistance.operit.ui.features.chat.webview.workspace.FileBrowser
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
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
import androidx.compose.material.icons.outlined.EditLocationAlt
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class BrowserLaunchTarget(
    val initialPath: String,
    val environment: String?,
)

private fun inferEnvironmentForProjectFolder(path: String): String? =
    WorkspaceEnvironment.inferForPath(path)

/**
 * 现代化工作区配置页：
 * - 若当前对话归属项目，置顶提供项目目录一键绑定；
 * - 按运行环境（Android 本地 / Linux 终端 / SAF 书签）直达升级版文件浏览器；
 * - 新建工作区模板收纳在底部抽屉，视觉统一至 KiyoriSettingsTheme。
 */
@Composable
fun WorkspaceSetup(
    chatId: String,
    isVisible: Boolean = true,
    workspaceRepository: ConversationWorkspaceRepository? = null,
    onBindWorkspace: suspend (String, String?) -> Unit,
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val existingWorkspace = remember(chatId) { File(getWorkspacePath(context, chatId)) }
    val defaultVisibleRoot = remember(context) {
        runCatching { KiyoriArtifactStoragePolicy.androidAbsoluteRoot(context) }
            .getOrElse { File(context.filesDir, "workspace") }
    }
    val defaultLinuxRoot = remember(context) {
        runCatching { KiyoriArtifactStoragePolicy.root(context, "linux") }.getOrDefault("/workspace")
    }

    var browserTarget by remember(chatId) { mutableStateOf<BrowserLaunchTarget?>(null) }
    var showTemplateSheet by remember(chatId) { mutableStateOf(false) }
    var showDirectPathDialog by remember(chatId) { mutableStateOf(false) }
    var directPathInput by remember(chatId) { mutableStateOf("") }
    var busyMessage by remember(chatId) { mutableStateOf<String?>(null) }
    var errorMessage by remember(chatId) { mutableStateOf<String?>(null) }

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

    val isBusy = busyMessage != null

    fun createAndBind(create: () -> File) {
        if (isBusy) return
        errorMessage = null
        busyMessage = localizedResources.getString(R.string.workspace_template_importing)
        scope.launch {
            try {
                val directory = withContext(Dispatchers.IO) { create() }
                onBindWorkspace(directory.absolutePath, null)
                showTemplateSheet = false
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
        createAndBind { createAndGetDefaultWorkspace(context, chatId, projectType) }
    }

    fun importToolPkgWorkspaceTemplate(template: PackageManager.ToolPkgWorkspaceTemplate) {
        createAndBind {
            createWorkspaceFromTemplate(context, chatId) { directory ->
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

    BackHandler(enabled = isVisible && browserTarget != null) { browserTarget = null }

    if (isVisible && browserTarget != null) {
        val target = browserTarget!!
        FileBrowser(
            initialPath = target.initialPath,
            environment = target.environment,
            projectFolderPaths = projectPaths,
            onBindWorkspace = { path, env -> onBindWorkspace(path, env) },
            onCancel = { browserTarget = null },
        )
    } else {
        val surfaces = kiyoriSurfaceColors()
        val setupScrollState = rememberScrollState()
        Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(surfaces.groupedPage)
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
                        .padding(horizontal = 16.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // 顶部引导头
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        KiyoriSemanticIconBadge(
                            imageVector = Icons.Outlined.Workspaces,
                            tone = KiyoriSemanticTone.BLUE,
                            contentDescription = null,
                            containerSize = 48.dp,
                            iconSize = 24.dp,
                            shape = KiyoriUiShapes.card,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.setup_workspace),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.workspace_setup_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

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

                    // 区块 1：当前项目目录一键绑定（消除项目与工作区的割裂）
                    val boundProject = projectWithFolders
                    if (boundProject != null && boundProject.folders.isNotEmpty()) {
                        SetupSectionCard(
                            title = stringResource(R.string.workspace_setup_project_folders_section),
                            subtitle = boundProject.project.title,
                        ) {
                            boundProject.folders.forEachIndexed { index, folder ->
                                if (index > 0) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        modifier = Modifier.padding(horizontal = 14.dp),
                                    )
                                }
                                val inferredEnv = remember(folder.path) { inferEnvironmentForProjectFolder(folder.path) }
                                val envTone = if (inferredEnv == "linux") KiyoriSemanticTone.PURPLE else KiyoriSemanticTone.GREEN
                                val envLabel = if (inferredEnv == "linux") {
                                    stringResource(R.string.workspace_env_linux)
                                } else {
                                    stringResource(R.string.workspace_env_android)
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = !isBusy) {
                                            bindDirect(folder.path, inferredEnv)
                                        }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    KiyoriSemanticIconBadge(
                                        imageVector = if (inferredEnv == "linux") Icons.Outlined.Terminal else Icons.Outlined.Folder,
                                        tone = envTone,
                                        contentDescription = null,
                                        containerSize = 36.dp,
                                        iconSize = 18.dp,
                                        shape = KiyoriUiShapes.small,
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = folder.path.substringAfterLast('/').ifBlank { folder.path },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = folder.path,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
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
                    }

                    // 区块 2：按运行环境选择已有目录
                    SetupSectionCard(title = stringResource(R.string.workspace_setup_existing_section)) {
                        SetupEntryRow(
                            icon = Icons.Outlined.Workspaces,
                            tone = KiyoriSemanticTone.GREEN,
                            title = "打开默认工作目录（Android）",
                            description = defaultVisibleRoot.absolutePath,
                            enabled = !isBusy,
                            onClick = {
                                val startDir = defaultVisibleRoot.takeIf { it.isDirectory || it.mkdirs() }
                                    ?.absolutePath
                                    ?: Environment.getExternalStorageDirectory().absolutePath
                                browserTarget = BrowserLaunchTarget(startDir, null)
                            },
                        )
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            modifier = Modifier.padding(horizontal = 14.dp),
                        )
                        SetupEntryRow(
                            icon = Icons.Outlined.PhoneAndroid,
                            tone = KiyoriSemanticTone.BLUE,
                            title = stringResource(R.string.workspace_setup_android_title),
                            description = stringResource(R.string.workspace_setup_android_desc),
                            enabled = !isBusy,
                            onClick = {
                                val defaultAndroid = Environment.getExternalStorageDirectory()
                                    ?.takeIf { it.exists() && it.isDirectory }
                                    ?.absolutePath
                                    ?: defaultVisibleRoot.absolutePath
                                browserTarget = BrowserLaunchTarget(defaultAndroid, null)
                            },
                        )
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            modifier = Modifier.padding(horizontal = 14.dp),
                        )
                        SetupEntryRow(
                            icon = Icons.Outlined.Terminal,
                            tone = KiyoriSemanticTone.PURPLE,
                            title = stringResource(R.string.workspace_setup_linux_title),
                            description = "默认目录 $defaultLinuxRoot · 浏览终端文件系统",
                            enabled = !isBusy,
                            onClick = {
                                browserTarget = BrowserLaunchTarget(defaultLinuxRoot, "linux")
                            },
                        )
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            modifier = Modifier.padding(horizontal = 14.dp),
                        )
                        SetupEntryRow(
                            icon = Icons.Outlined.CloudQueue,
                            tone = KiyoriSemanticTone.CYAN,
                            title = stringResource(R.string.workspace_setup_saf_title),
                            description = stringResource(R.string.workspace_setup_saf_desc),
                            enabled = !isBusy,
                            onClick = {
                                val startDir = defaultVisibleRoot.takeIf { it.isDirectory || it.mkdirs() }
                                    ?.absolutePath
                                    ?: Environment.getExternalStorageDirectory().absolutePath
                                browserTarget = BrowserLaunchTarget(startDir, null)
                            },
                        )
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            modifier = Modifier.padding(horizontal = 14.dp),
                        )
                        SetupEntryRow(
                            icon = Icons.Outlined.EditLocationAlt,
                            tone = KiyoriSemanticTone.ORANGE,
                            title = stringResource(R.string.workspace_browser_jump_path),
                            description = stringResource(R.string.workspace_browser_jump_path_hint),
                            enabled = !isBusy,
                            onClick = {
                                directPathInput = ""
                                showDirectPathDialog = true
                            },
                        )
                    }

                    // 区块 3：从模板创建可见目录（落盘于默认工作目录，文件管理器立即可见）
                    SetupSectionCard(title = stringResource(R.string.workspace_setup_create_section)) {
                        if (existingWorkspace.isDirectory) {
                            SetupEntryRow(
                                icon = Icons.Outlined.Restore,
                                tone = KiyoriSemanticTone.GREEN,
                                title = stringResource(R.string.workspace_rebind_existing),
                                description = existingWorkspace.absolutePath,
                                enabled = !isBusy,
                                onClick = { createAndBind { existingWorkspace } },
                            )
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                modifier = Modifier.padding(horizontal = 14.dp),
                            )
                        }
                        SetupEntryRow(
                            icon = Icons.Outlined.CreateNewFolder,
                            tone = KiyoriSemanticTone.ORANGE,
                            title = stringResource(R.string.create_default_workspace),
                            description = "创建在 ${defaultVisibleRoot.absolutePath} 下，写入 .kiyori/config.json",
                            enabled = !isBusy,
                            onClick = {
                                errorMessage = null
                                showTemplateSheet = true
                            },
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                }
                KiyoriScrollStateHandle(
                    scrollState = setupScrollState,
                    modifier = Modifier.fillMaxSize().padding(vertical = 8.dp),
                )
            }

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
                                    text = envLabel,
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
                            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                            if (existingWorkspace.isDirectory) {
                                OutlinedButton(
                                    enabled = !isBusy,
                                    onClick = { createAndBind { existingWorkspace } },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(R.string.workspace_rebind_existing))
                                }
                            }

                            TemplateChoiceRow(
                                icon = Icons.Outlined.CreateNewFolder,
                                tone = KiyoriSemanticTone.BLUE,
                                title = stringResource(R.string.workspace_project_type_blank_title),
                                description = stringResource(R.string.workspace_project_type_blank_description),
                                enabled = !isBusy,
                                onClick = { bindBuiltInWorkspace("blank") },
                            )
                            TemplateChoiceRow(
                                icon = Icons.Outlined.Description,
                                tone = KiyoriSemanticTone.GREEN,
                                title = stringResource(R.string.workspace_project_type_office_title),
                                description = stringResource(R.string.workspace_project_type_office_description),
                                enabled = !isBusy,
                                onClick = { bindBuiltInWorkspace("office") },
                            )
                            TemplateChoiceRow(
                                icon = Icons.Outlined.Language,
                                tone = KiyoriSemanticTone.CYAN,
                                title = stringResource(R.string.workspace_project_type_web_title),
                                description = stringResource(R.string.workspace_project_type_web_description),
                                enabled = !isBusy,
                                onClick = { bindBuiltInWorkspace(null) },
                            )
                            TemplateChoiceRow(
                                icon = Icons.Outlined.PhoneAndroid,
                                tone = KiyoriSemanticTone.GREEN,
                                title = stringResource(R.string.workspace_project_type_android_title),
                                description = stringResource(R.string.workspace_project_type_android_description),
                                enabled = !isBusy,
                                onClick = { bindBuiltInWorkspace("android") },
                            )
                            TemplateChoiceRow(
                                icon = Icons.Outlined.Code,
                                tone = KiyoriSemanticTone.PURPLE,
                                title = stringResource(R.string.workspace_project_type_python_title),
                                description = stringResource(R.string.workspace_project_type_python_description),
                                enabled = !isBusy,
                                onClick = { bindBuiltInWorkspace("python") },
                            )
                            TemplateChoiceRow(
                                icon = Icons.Outlined.Terminal,
                                tone = KiyoriSemanticTone.ORANGE,
                                title = stringResource(R.string.workspace_project_type_node_title),
                                description = stringResource(R.string.workspace_project_type_node_description),
                                enabled = !isBusy,
                                onClick = { bindBuiltInWorkspace("node") },
                            )
                            TemplateChoiceRow(
                                icon = Icons.Outlined.Code,
                                tone = KiyoriSemanticTone.BLUE,
                                title = stringResource(R.string.workspace_project_type_typescript_title),
                                description = stringResource(R.string.workspace_project_type_typescript_description),
                                enabled = !isBusy,
                                onClick = { bindBuiltInWorkspace("typescript") },
                            )
                            TemplateChoiceRow(
                                icon = Icons.Outlined.Settings,
                                tone = KiyoriSemanticTone.ORANGE,
                                title = stringResource(R.string.workspace_project_type_java_title),
                                description = stringResource(R.string.workspace_project_type_java_description),
                                enabled = !isBusy,
                                onClick = { bindBuiltInWorkspace("java") },
                            )
                            TemplateChoiceRow(
                                icon = Icons.Outlined.Build,
                                tone = KiyoriSemanticTone.CYAN,
                                title = stringResource(R.string.workspace_project_type_go_title),
                                description = stringResource(R.string.workspace_project_type_go_description),
                                enabled = !isBusy,
                                onClick = { bindBuiltInWorkspace("go") },
                            )

                            if (toolPkgWorkspaceTemplates.isNotEmpty()) {
                                Text(
                                    text = stringResource(R.string.workspace_project_type_toolpkg_section),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 6.dp),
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
private fun SetupSectionCard(
    title: String,
    subtitle: String? = null,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = KiyoriUiShapes.card,
            color = kiyoriSurfaceColors().card,
            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        KiyoriSemanticIconBadge(
            imageVector = icon,
            tone = tone,
            contentDescription = null,
            containerSize = 38.dp,
            iconSize = 20.dp,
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
                .padding(horizontal = 14.dp, vertical = 12.dp),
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
                    fontWeight = FontWeight.Medium,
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
