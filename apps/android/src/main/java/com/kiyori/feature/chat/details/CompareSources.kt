package com.kiyori.feature.chat.details

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.kiyori.data.agent.*
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.platform.services.core.AgentTaskController
import com.kiyori.platform.services.core.UnsupportedTaskChat
import com.kiyori.runtime.tools.projectFileAccess
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun Exception.sourceError() =
    when ((this as? SourceProblem)?.issue) {
        SourceIssue.SIZE -> R.string.agent_pair_size
        SourceIssue.FORMAT -> R.string.agent_pair_format
        SourceIssue.SENSITIVE -> R.string.agent_pair_sensitive
        SourceIssue.RANGE -> R.string.agent_pair_limit
        SourceIssue.ACCESS -> R.string.agent_pair_access
        else -> R.string.agent_pair_changed
    }

@Composable
internal fun CompareSources(
    project: AgentProject,
    materials: List<ProjectMaterial>,
    chats: Map<String, ProjectChatSummary>,
    repository: AgentTaskRepository,
    controller: AgentTaskController?,
    dismiss: () -> Unit,
    created: (AgentTask) -> Unit,
    revision: AgentTask? = null,
    destination: TaskDestination? = null,
) {
    // 选择和正文只活在本次弹窗内。关闭或归属发生变化时取消读取，不从保存状态恢复授权。
    val old = revision?.plan?.comparison
    var selected by remember { mutableStateOf(if (old == null) emptyList() else materials) }
    var pages by remember { mutableStateOf(emptyList<SourcePreview>()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var goal by remember { mutableStateOf(revision?.plan?.goal.orEmpty()) }
    var versions by remember { mutableStateOf<List<SourceVersion>?>(null) }
    var choice by remember { mutableStateOf<Pair<TaskDestination, ComparisonPlan>?>(null) }
    var discard by remember { mutableStateOf(false) }
    fun close() {
        if (goal.isNotBlank()) discard = true else dismiss()
    }
    fun back() {
        if (busy && pages.isNotEmpty()) return
        if (choice != null) {
            choice = null
            return
        }
        if (versions != null) {
            versions = null
            return
        }
        if (pages.isEmpty()) close() else pages = emptyList()
    }
    val starts = remember(pages) { pages.indices.map { (old?.sources?.get(it)?.first ?: 1).toString() }.toMutableStateList() }
    val ends =
        remember(pages) {
            pages
                .mapIndexed { i, p ->
                    (old?.sources?.get(i)?.last ?: minOf(40, p.lines.size)).toString()
                }
                .toMutableStateList()
        }
    val steps = listOf(R.string.agent_evidence_a, R.string.agent_evidence_b, R.string.agent_evidence_report).map { stringResource(it) }
    val criteria = stringResource(R.string.agent_evidence_criteria)
    fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = 0
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error =
                    when (failure) {
                        is UnsupportedTaskChat -> R.string.agent_evidence_unsupported
                        is TaskConflict -> R.string.agent_task_conflict
                        is IllegalArgumentException -> R.string.agent_task_limits
                        else -> failure.sourceError()
                    }
            } finally {
                busy = false
            }
        }
    }
    if (discard) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.close),
            message = stringResource(R.string.agent_discard_hint),
            busy = false,
            onDismiss = { discard = false },
            onConfirm = dismiss,
        )
    }
    Dialog(::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val surfaces = kiyoriSurfaceColors()
        Surface(Modifier.fillMaxSize(), color = surfaces.groupedPage) {
            Column(
                Modifier
                    .fillMaxSize()
                    .imePadding()
                    .wrapContentWidth()
                    .widthIn(max = 720.dp)
                    .fillMaxWidth(),
            ) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (pages.isNotEmpty()) {
                                IconButton(::back) {
                                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
                                }
                            }
                            Text(
                                text = stringResource(R.string.agent_compare),
                                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            IconButton(::close, enabled = !busy || pages.isEmpty()) {
                                Icon(Icons.Outlined.Close, stringResource(R.string.close))
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                    }
                }
                val target = choice
                if (error != 0 && pages.isNotEmpty()) {
                    Text(
                        text = stringResource(error),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
                if (busy && pages.isNotEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (target != null && controller != null) {
                    val (chat, comparison) = target
                    LazyColumn(
                        modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 14.dp),
                    ) {
                        item {
                            WorkspaceSectionCard {
                                Text(goal, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                                WorkspaceMeta(chat.title + " · " + comparison.modelName)
                                if (revision == null) {
                                    TextButton({ choice = null; error = 0 }, enabled = !busy) {
                                        Text(stringResource(R.string.agent_pick_chat))
                                    }
                                } else {
                                    Text(stringResource(R.string.agent_revision_effect), style = MaterialTheme.typography.bodyMedium)
                                    WorkspaceMeta(stringResource(R.string.agent_auto_remaining, revision.plan.remainingAttempts, 0))
                                }
                                WorkspaceMeta(stringResource(R.string.agent_evidence_limits))
                            }
                        }
                        itemsIndexed(steps) { i, label ->
                            WorkspaceSectionCard {
                                Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                comparison.sources.getOrNull(i)?.let { ref ->
                                    WorkspaceMeta(
                                        ref.relativePath + " · L" + ref.first + "–" + ref.last + " · " + ref.rawSha.take(12),
                                    )
                                }
                            }
                        }
                        item {
                            WorkspaceSectionCard {
                                Text(criteria, style = MaterialTheme.typography.bodyMedium)
                                WorkspaceMeta(stringResource(R.string.agent_evidence_privacy))
                                WorkspaceMeta(stringResource(R.string.agent_save_only))
                            }
                        }
                    }
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                            Button(
                                onClick = {
                                    perform {
                                        if (controller.comparisonPlan(chat.id, comparison.sources) != comparison) throw TaskConflict()
                                        val draft = TaskDraft(goal, criteria, steps.joinToString("\n"))
                                        created(
                                            if (revision == null) repository.createComparison(chat, draft, comparison, pages)
                                            else repository.reviseComparison(revision, chat, draft, comparison, pages),
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                enabled = !busy,
                            ) {
                                Text(stringResource(if (revision == null) R.string.agent_task_new else R.string.save))
                            }
                        }
                    }
                } else if (versions != null && controller != null) {
                    var query by remember { mutableStateOf("") }
                    var page by remember { mutableIntStateOf(0) }
                    Column(Modifier.weight(1f)) {
                        Surface(color = MaterialTheme.colorScheme.surface) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                WorkspaceHeading(stringResource(R.string.agent_pick_chat))
                                WorkspaceSearch(query, R.string.agent_search_source) { query = it; page = 0 }
                            }
                        }
                        key(query, page) {
                            CenterPage(
                                source = { repository.destinations(query, project.projectId, page) },
                                state = rememberLazyListState(),
                                page = page,
                                onPage = { page = it },
                                empty = if (query.isBlank()) R.string.agent_task_source_empty else R.string.no_matching_chats_adjust_filter,
                                header = {
                                    Box(Modifier.padding(vertical = 8.dp)) {
                                        WorkspaceMeta(stringResource(R.string.agent_pick_hint))
                                    }
                                },
                                id = { it.id },
                            ) { chat ->
                                WorkspaceRow(
                                    title = chat.title,
                                    icon = Icons.Outlined.ChatBubbleOutline,
                                    updated = null,
                                    onClick = {
                                        perform { choice = chat to controller.comparisonPlan(chat.id, checkNotNull(versions)) }
                                    },
                                ) {
                                    WorkspaceMeta(chat.workspace ?: stringResource(R.string.agent_no_workspace))
                                }
                            }
                        }
                    }
                } else if (pages.isEmpty()) {
                    LazyColumn(
                        modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                        contentPadding = PaddingValues(vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item { WorkspaceMeta(stringResource(R.string.agent_local_scope)) }
                        itemsIndexed(
                            materials,
                            key = { _, m -> m.chatId.length.toString() + ":" + m.chatId + m.relativePath },
                        ) { _, m ->
                            val index = selected.indexOf(m)
                            val enabled = revision == null && !busy && (index >= 0 || selected.size < 2)
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = KiyoriUiShapes.card,
                                color =
                                    if (index >= 0) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                                    else MaterialTheme.colorScheme.surface,
                                border =
                                    BorderStroke(
                                        width = if (index >= 0) 1.dp else 0.5.dp,
                                        color =
                                            if (index >= 0) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                                    ),
                            ) {
                                Row(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .toggleable(index >= 0, enabled, Role.Checkbox) {
                                                selected = if (it) selected + m else selected - m
                                                error = 0
                                            }
                                            .padding(horizontal = 14.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(index >= 0, null, enabled = enabled)
                                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                        Text(m.relativePath, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        WorkspaceMeta(chats[m.chatId]?.title.orEmpty() + " · " + workspaceTime(m.observedAt))
                                    }
                                    if (index >= 0) {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(28.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = "AB"[index].toString(),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (error != 0) {
                        Text(
                            text = stringResource(error),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                            Button(
                                onClick = {
                                    if (!busy) {
                                        busy = true
                                        error = 0
                                        scope.launch {
                                            try {
                                                pages = repository.readPair(project, selected, projectFileAccess(context))
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (failure: Exception) {
                                                error = failure.sourceError()
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                enabled = selected.size == 2 && !busy,
                            ) {
                                Text(stringResource(R.string.agent_read_pair) + " · " + selected.size + "/2")
                            }
                        }
                    }
                } else {
                    var side by remember { mutableIntStateOf(0) }
                    val excerpts =
                        pages.mapIndexed { i, page ->
                            remember(starts[i], ends[i]) {
                                try {
                                    page.excerpt(starts[i].toIntOrNull() ?: 0, ends[i].toIntOrNull() ?: 0)
                                } catch (_: SourceProblem) {
                                    null
                                }
                            }
                        }
                    val count = excerpts.filterNotNull().sumOf { it.codePointCount(0, it.length) }
                    val valid = null !in excerpts && count <= EXCERPT_LIMIT
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        WorkspaceTabs(
                            listOf(0, 1),
                            side,
                            { "AB"[it].toString() + " · " + stringResource(R.string.agent_line_count, pages[it].lines.size) },
                        ) { side = it }
                    }
                    val page = pages[side]
                    key(side) {
                        LazyColumn(
                            modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 12.dp),
                        ) {
                            item {
                                WorkspaceSectionCard {
                                    if (controller != null) {
                                        KiyoriOutlinedTextField(
                                            value = goal,
                                            onValueChange = { if (it.length <= 1200) goal = it },
                                            modifier = Modifier.fillMaxWidth(),
                                            label = { Text(stringResource(R.string.agent_evidence_goal)) },
                                        )
                                    }
                                    Text(selected[side].relativePath, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    WorkspaceMeta(workspaceTime(page.observedAt) + " · SHA-256 " + page.rawSha.take(16))
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        listOf(starts, ends).forEachIndexed { index, values ->
                                            KiyoriOutlinedTextField(
                                                value = values[side],
                                                onValueChange = { text ->
                                                    if (text.length <= 6 && text.all { it in '0'..'9' }) values[side] = text
                                                },
                                                modifier = Modifier.weight(1f),
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                label = {
                                                    Text(stringResource(if (index == 0) R.string.agent_first_line else R.string.agent_last_line))
                                                },
                                            )
                                        }
                                    }
                                    if (!valid) {
                                        Text(
                                            text = stringResource(R.string.agent_pair_limit),
                                            color = MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                }
                            }
                            if (excerpts[side] != null) {
                                val first = starts[side].toInt()
                                items(ends[side].toInt() - first + 1, key = { first + it }) { offset ->
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = KiyoriUiShapes.small,
                                        color = MaterialTheme.colorScheme.surface,
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Text(
                                                text = (first + offset).toString(),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontFamily = FontFamily.Monospace,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                            Text(
                                                text = page.lines[first + offset - 1],
                                                style = MaterialTheme.typography.bodyMedium,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "A + B · $count / $EXCERPT_LIMIT",
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                if (controller != null) {
                                    Button(
                                        onClick = {
                                            if (side == 0) {
                                                side = 1
                                            } else {
                                                val refs =
                                                    pages.mapIndexed { i, p ->
                                                        p.version(selected[i], starts[i].toInt(), ends[i].toInt())
                                                    }
                                                if (revision == null) {
                                                    versions = refs
                                                    error = 0
                                                } else {
                                                    perform {
                                                        val chat = checkNotNull(destination)
                                                        choice = chat to controller.comparisonPlan(chat.id, refs)
                                                    }
                                                }
                                            }
                                        },
                                        enabled = if (side == 0) excerpts[0] != null else valid && goal.isNotBlank(),
                                    ) {
                                        Text(
                                            if (side == 0) stringResource(R.string.agent_next_page) + " · B"
                                            else stringResource(if (revision == null) R.string.agent_pick_chat else R.string.agent_next_page),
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
