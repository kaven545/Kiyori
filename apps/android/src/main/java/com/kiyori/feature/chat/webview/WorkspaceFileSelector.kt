package com.kiyori.feature.chat.webview

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.kiyori.data.skill.SkillRepository
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.chat.viewmodel.ChatViewModel
import com.kiyori.platform.util.FileUtils
import com.kiyori.runtime.extensions.toolpkg.PackageManager as ToolPackageManager
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.runtime.workspace.GitIgnoreFilter
import com.kiyori.ui.components.KiyoriFolderIcon
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val MAX_FILE_SUGGESTIONS = 10

private val workspaceFileSuggestionComparator =
    compareBy<WorkspaceFileSuggestion> { it.score }
        .thenBy { it.relativePath.lowercase() }

private data class WorkspaceFileSuggestion(
    val relativePath: String,
    val displayName: String,
    val parentPath: String,
    val isDirectory: Boolean,
    val score: Int,
)

private enum class MentionPackageKind {
    PACKAGE,
    SKILL,
    MCP,
}

private data class MentionPackageSuggestion(
    val packageName: String,
    val title: String,
    val description: String,
    val kind: MentionPackageKind,
)

private sealed interface WorkspaceFileSuggestionLoadState {
    object Loading : WorkspaceFileSuggestionLoadState

    data class Ready(
        val suggestions: List<WorkspaceFileSuggestion>,
    ) : WorkspaceFileSuggestionLoadState
}

@Composable
fun MentionSuggestionPanel(
    modifier: Modifier = Modifier,
    viewModel: ChatViewModel,
    onFileSelected: (String) -> Unit,
    onPackageSelected: (String) -> Unit,
    onEngineSlashCommandSelected: ((com.kiyori.feature.chat.components.style.input.common.EngineSlashCommand) -> Unit)? = null,
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val chatHistories by viewModel.chatHistories.collectAsState()
    val currentChatId by viewModel.currentChatId.collectAsState()
    val searchQuery by viewModel.mentionSearchQuery.collectAsState()
    val suggestionTriggerChar by viewModel.mentionSuggestionTriggerChar.collectAsState()
    val isSlashTrigger = suggestionTriggerChar == '/'
    val showFileSuggestions = !isSlashTrigger
    val isGenerating by viewModel.isLoading.collectAsState()
    val execution = com.kiyori.ui.engines.LocalConversationExecution.current
    val engineAssembly = remember(context) { com.kiyori.integration.ai.engines.EngineAssembly.getInstance(context) }
    val activeEngineId = execution?.engineId ?: com.kiyori.capability.engines.EngineId.KIYORI
    val engineSlashCommands = remember(activeEngineId, searchQuery, isSlashTrigger, isGenerating, execution?.bound, currentChatId) {
        if (!isSlashTrigger || activeEngineId == com.kiyori.capability.engines.EngineId.KIYORI) {
            emptyList()
        } else {
            val canCompact = currentChatId != null && activeEngineId == com.kiyori.capability.engines.EngineId.CODEX &&
                engineAssembly.compactionCoordinator.canCompact(
                    chatId = currentChatId!!,
                    hasBoundThread = execution?.bound == true,
                    hasValidGrantAndRuntime = true,
                    isGeneratingOrQueued = isGenerating,
                    hasPendingApproval = false,
                )
            com.kiyori.feature.chat.components.style.input.common.EngineSlashCommands.resolveForEngine(
                engineId = activeEngineId,
                query = searchQuery,
                canCompact = canCompact,
                isGenerating = isGenerating,
                isBound = execution?.bound == true,
            )
        }
    }
    val currentChat = chatHistories.find { it.id == currentChatId }
    val workspacePath = currentChat?.workspace
    val workspaceDir = remember(workspacePath) { workspacePath?.let(::File) }
    val toolHandler = remember { AIToolHandler.getInstance(context.applicationContext) }
    val packageManager = remember {
        ToolPackageManager.getInstance(context.applicationContext, toolHandler)
    }
    val skillRepository = remember { SkillRepository.getInstance(context.applicationContext) }

    val allPackageSuggestions by
        produceState<List<MentionPackageSuggestion>?>(initialValue = null) {
            value =
                withContext(Dispatchers.IO) {
                    buildMentionPackageOptions(
                        context = context.applicationContext,
                        packageManager = packageManager,
                        skillRepository = skillRepository,
                    )
                }
        }
    val packageSuggestions =
        remember(allPackageSuggestions, searchQuery) {
            allPackageSuggestions?.let { suggestions ->
                filterMentionPackageSuggestions(suggestions, searchQuery)
            }
        }

    val fileSuggestionState by
        produceState<WorkspaceFileSuggestionLoadState>(
            initialValue = WorkspaceFileSuggestionLoadState.Loading,
            key1 = workspacePath,
            key2 = searchQuery,
            key3 = showFileSuggestions,
        ) {
            if (!showFileSuggestions) {
                value = WorkspaceFileSuggestionLoadState.Ready(emptyList())
            } else {
                value = WorkspaceFileSuggestionLoadState.Loading
                value =
                    WorkspaceFileSuggestionLoadState.Ready(
                        if (workspaceDir != null && workspaceDir.exists() && workspaceDir.isDirectory) {
                            withContext(Dispatchers.IO) {
                                loadWorkspaceFileSuggestions(workspaceDir, searchQuery)
                            }
                        } else {
                            emptyList()
                        },
                    )
            }
        }

    val colors = MaterialTheme.colorScheme
    val panelShape = KiyoriUiShapes.card

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .border(1.dp, colors.outlineVariant.copy(alpha = 0.32f), panelShape)
                .clip(panelShape)
                // 建议菜单属于弹窗，不能继承输入框的透明/玻璃效果而露出灰底。
                .background(kiyoriSurfaceColors().popup),
    ) {
        LazyColumn(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp)
                    .heightIn(max = 280.dp)
        ) {
            item {
                MentionSuggestionSectionHeader(
                    title = localizedResources.getString(R.string.mention_selector_packages_section),
                )
            }

            when (val suggestions = packageSuggestions) {
                null -> item { MentionSuggestionLoadingRow() }
                else ->
                    if (suggestions.isEmpty()) {
                        item {
                            MentionSuggestionEmptyRow(
                                text =
                                    if (searchQuery.isBlank()) {
                                        localizedResources.getString(R.string.attachment_package_empty)
                                    } else {
                                        localizedResources.getString(R.string.attachment_package_search_empty)
                                    },
                            )
                        }
                    } else {
                        items(items = suggestions, key = { it.packageName }) { suggestion ->
                            MentionSuggestionPackageRow(
                                icon = Icons.Default.AutoAwesome,
                                iconTint = mentionPackageColor(suggestion.kind, colors),
                                title = suggestion.title,
                                subtitle = buildMentionPackageSubtitle(suggestion),
                                onClick = { onPackageSelected(suggestion.packageName) },
                            )
                        }
                    }
            }

            if (isSlashTrigger && activeEngineId != com.kiyori.capability.engines.EngineId.KIYORI) {
                item(key = "engine_slash_divider") {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = colors.outlineVariant.copy(alpha = 0.32f),
                    )
                }
                item(key = "engine_slash_header") {
                    val groupTitle = when (activeEngineId) {
                        com.kiyori.capability.engines.EngineId.CODEX -> "Codex · 当前对话"
                        com.kiyori.capability.engines.EngineId.DEEPSEEK_HARNESS -> "DeepSeek Harness · 当前对话"
                        else -> "引擎命令"
                    }
                    MentionSuggestionSectionHeader(title = groupTitle)
                }
                if (engineSlashCommands.isEmpty()) {
                    item(key = "engine_slash_empty") {
                        MentionSuggestionEmptyRow(text = "没有匹配的命令")
                    }
                } else {
                    items(items = engineSlashCommands, key = { it.id }) { cmd ->
                        val subtitle = if (cmd.enabled) cmd.title else "${cmd.title} · ${cmd.disabledReason ?: "当前不可用"}"
                        MentionSuggestionPackageRow(
                            icon = Icons.Default.AutoAwesome,
                            iconTint = if (cmd.enabled) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.45f),
                            title = cmd.command,
                            subtitle = subtitle,
                            onClick = {
                                if (cmd.enabled) {
                                    onEngineSlashCommandSelected?.invoke(cmd)
                                }
                            },
                        )
                    }
                }
            }

            if (showFileSuggestions) {
                item {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = colors.outlineVariant.copy(alpha = 0.32f),
                    )
                }

                item {
                    MentionSuggestionSectionHeader(
                        title = localizedResources.getString(R.string.mention_selector_files_section),
                    )
                }

                when {
                    workspacePath.isNullOrBlank() -> {
                        item {
                            MentionSuggestionEmptyRow(
                                text = localizedResources.getString(R.string.chat_not_bound_to_workspace),
                            )
                        }
                    }
                    workspaceDir == null || !workspaceDir.exists() || !workspaceDir.isDirectory -> {
                        item {
                            MentionSuggestionEmptyRow(
                                text = localizedResources.getString(R.string.workspace_directory_invalid),
                            )
                        }
                    }
                    else -> {
                        when (val suggestionsState = fileSuggestionState) {
                            WorkspaceFileSuggestionLoadState.Loading -> {
                                item { MentionSuggestionLoadingRow() }
                            }
                            is WorkspaceFileSuggestionLoadState.Ready -> {
                                val suggestions = suggestionsState.suggestions
                                if (suggestions.isEmpty()) {
                                    item {
                                        MentionSuggestionEmptyRow(
                                            text =
                                                if (searchQuery.isBlank()) {
                                                    localizedResources.getString(R.string.mention_selector_files_idle)
                                                } else {
                                                    localizedResources.getString(R.string.mention_selector_files_empty)
                                                },
                                        )
                                    }
                                } else {
                                    items(items = suggestions, key = { it.relativePath }) { suggestion ->
                                        MentionSuggestionFileRow(
                                            icon =
                                                if (suggestion.isDirectory) {
                                                    Icons.Default.Folder
                                                } else {
                                                    Icons.Default.Description
                                                },
                                            iconTint =
                                                if (suggestion.isDirectory) {
                                                    colors.secondary
                                                } else {
                                                    colors.primary
                                                },
                                            title = suggestion.displayName,
                                            detail = suggestion.parentPath,
                                            onClick = { onFileSelected(suggestion.relativePath) },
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

@Composable
private fun MentionSuggestionSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
    )
}

@Composable
private fun MentionSuggestionLoadingRow() {
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            strokeWidth = 2.dp,
        )
    }
}

@Composable
private fun MentionSuggestionEmptyRow(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
    )
}

@Composable
private fun MentionSuggestionPackageRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val rowShape = KiyoriUiShapes.control
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressedBackground =
        when {
            isPressed -> colors.secondaryContainer.copy(alpha = 0.52f)
            else -> Color.Transparent
        }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 1.dp)
                .clip(rowShape)
                .background(pressedBackground)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick,
                )
                .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        KiyoriFolderIcon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(14.dp).padding(top = 1.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun MentionSuggestionFileRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    detail: String,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val rowShape = KiyoriUiShapes.control
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressedBackground =
        if (isPressed) {
            colors.secondaryContainer.copy(alpha = 0.52f)
        } else {
            Color.Transparent
        }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 1.dp)
                .clip(rowShape)
                .background(pressedBackground)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick,
                )
                .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KiyoriFolderIcon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(14.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text =
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Medium)) {
                        append(title)
                    }
                    if (detail.isNotBlank()) {
                        append("  ")
                        withStyle(SpanStyle(color = colors.onSurfaceVariant)) {
                            append(detail)
                        }
                    }
                },
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun mentionPackageColor(
    kind: MentionPackageKind,
    colors: androidx.compose.material3.ColorScheme,
): Color {
    return when (kind) {
        MentionPackageKind.PACKAGE -> colors.primary
        MentionPackageKind.SKILL -> colors.secondary
        MentionPackageKind.MCP -> colors.tertiary
    }
}

private fun filterMentionPackageSuggestions(
    suggestions: List<MentionPackageSuggestion>,
    searchQuery: String,
): List<MentionPackageSuggestion> {
    val normalizedQuery = searchQuery.trim().lowercase()
    return suggestions
        .mapNotNull { suggestion ->
            scoreMentionPackageSuggestion(suggestion, normalizedQuery)?.let { score ->
                suggestion to score
            }
        }
        .sortedWith(
            compareBy<Pair<MentionPackageSuggestion, Int>> { it.second }
                .thenBy { it.first.title.lowercase() },
        )
        .map { it.first }
}

private fun scoreMentionPackageSuggestion(
    suggestion: MentionPackageSuggestion,
    query: String,
): Int? {
    if (query.isBlank()) return 4

    val title = suggestion.title.lowercase()
    val packageName = suggestion.packageName.lowercase()
    val description = suggestion.description.lowercase()
    return when {
        packageName.startsWith(query) -> 0
        title.startsWith(query) -> 1
        packageName.contains(query) -> 2
        title.contains(query) -> 3
        description.contains(query) -> 4
        else -> null
    }
}

private fun buildMentionPackageOptions(
    context: Context,
    packageManager: ToolPackageManager,
    skillRepository: SkillRepository,
): List<MentionPackageSuggestion> {
    val options = linkedMapOf<String, MentionPackageSuggestion>()

    packageManager.getAvailablePackages().toSortedMap().forEach { (packageName, toolPackage) ->
        if (packageManager.isToolPkgContainer(packageName)) {
            return@forEach
        }

        options.putIfAbsent(
            packageName,
            MentionPackageSuggestion(
                packageName = packageName,
                title = toolPackage.displayName.resolve(context).ifBlank { packageName },
                description = toolPackage.description.resolve(context),
                kind = MentionPackageKind.PACKAGE,
            ),
        )
    }

    skillRepository.getAiVisibleSkillPackages().toSortedMap().forEach { (skillName, skillPackage) ->
        options.putIfAbsent(
            skillName,
            MentionPackageSuggestion(
                packageName = skillName,
                title = skillName,
                description = skillPackage.description,
                kind = MentionPackageKind.SKILL,
            ),
        )
    }

    packageManager.getAvailableServerPackages().toSortedMap().forEach { (serverName, serverConfig) ->
        options.putIfAbsent(
            serverName,
            MentionPackageSuggestion(
                packageName = serverName,
                title = serverConfig.name.ifBlank { serverName },
                description = serverConfig.description,
                kind = MentionPackageKind.MCP,
            ),
        )
    }

    return options.values.toList()
}

private fun buildMentionPackageSubtitle(suggestion: MentionPackageSuggestion): String {
    val typeLabel =
        when (suggestion.kind) {
            MentionPackageKind.PACKAGE -> "工具包"
            MentionPackageKind.SKILL -> "Skill 包"
            MentionPackageKind.MCP -> "MCP 包"
        }

    val metaParts = buildList {
        if (!suggestion.packageName.equals(suggestion.title, ignoreCase = false)) {
            add(suggestion.packageName)
        }
        add(typeLabel)
        if (suggestion.description.isNotBlank()) {
            add(suggestion.description)
        }
    }
    return metaParts.joinToString(" · ")
}

private suspend fun loadWorkspaceFileSuggestions(
    workspaceDir: File,
    searchQuery: String,
): List<WorkspaceFileSuggestion> {
    val coroutineContext = currentCoroutineContext()
    val normalizedQuery = searchQuery.trim().lowercase()
    coroutineContext.ensureActive()
    val gitignoreRules = GitIgnoreFilter.loadRules(workspaceDir)
    coroutineContext.ensureActive()
    val candidateEntries =
        if (normalizedQuery.isBlank()) {
            coroutineContext.ensureActive()
            workspaceDir.listFiles()?.asSequence() ?: emptySequence()
        } else {
            workspaceDir
                .walkTopDown()
                .onEnter { directory ->
                    coroutineContext.ensureActive()
                    GitIgnoreFilter.shouldEnterDirectory(directory, workspaceDir, gitignoreRules)
                }
                .drop(1)
        }

    val bestSuggestions = ArrayList<WorkspaceFileSuggestion>(MAX_FILE_SUGGESTIONS)
    for (entry in candidateEntries) {
        coroutineContext.ensureActive()

        if (GitIgnoreFilter.shouldIgnore(entry, workspaceDir, gitignoreRules)) {
            continue
        }
        if (entry.isFile && !FileUtils.isTextBasedFile(entry)) {
            continue
        }

        val relativePath = entry.relativeTo(workspaceDir).path.replace(File.separatorChar, '/')
        val parentPath =
            relativePath.substringBeforeLast('/', missingDelimiterValue = "").trim()
        val displayName = entry.name.ifBlank { relativePath }
        val score =
            scoreWorkspaceFileSuggestion(
                relativePath = relativePath,
                displayName = displayName,
                parentPath = parentPath,
                isDirectory = entry.isDirectory,
                query = normalizedQuery,
            ) ?: continue

        bestSuggestions.offerWorkspaceSuggestion(
            WorkspaceFileSuggestion(
                relativePath = relativePath,
                displayName = displayName,
                parentPath = parentPath,
                isDirectory = entry.isDirectory,
                score = score,
            ),
        )
    }

    return bestSuggestions
}

private fun MutableList<WorkspaceFileSuggestion>.offerWorkspaceSuggestion(
    suggestion: WorkspaceFileSuggestion,
) {
    val insertIndex =
        binarySearch(suggestion, workspaceFileSuggestionComparator).let { index ->
            if (index >= 0) {
                index
            } else {
                -index - 1
            }
        }

    if (insertIndex >= MAX_FILE_SUGGESTIONS) {
        return
    }

    add(insertIndex, suggestion)
    if (size > MAX_FILE_SUGGESTIONS) {
        removeAt(lastIndex)
    }
}

private fun scoreWorkspaceFileSuggestion(
    relativePath: String,
    displayName: String,
    parentPath: String,
    isDirectory: Boolean,
    query: String,
): Int? {
    val normalizedName = displayName.lowercase()
    val normalizedPath = relativePath.lowercase()
    val normalizedParentPath = parentPath.lowercase()
    val depth = relativePath.count { it == '/' }

    if (query.isBlank()) {
        return if (isDirectory) {
            depth
        } else {
            20 + depth
        }
    }

    val baseScore =
        when {
            normalizedName == query -> 0
            normalizedPath == query -> 1
            normalizedName.startsWith(query) -> 2
            normalizedPath.startsWith(query) -> 3
            normalizedParentPath.contains(query) -> 4
            normalizedName.contains(query) -> 5
            normalizedPath.contains(query) -> 6
            else -> return null
        }

    return if (isDirectory) {
        baseScore * 2
    } else {
        baseScore * 2 + 1
    }
}
