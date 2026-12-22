package com.kiyori.ui.engines

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.capability.engines.EngineItemKind
import com.kiyori.capability.engines.PatchProposalState
import com.kiyori.data.engines.WritebackResult
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.engines.CodexImageGeneration
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ToolAccess(
    val groups: Set<String> = emptySet(), val grant: String? = null, val config: String? = null,
)

@Composable
internal fun ConversationActivity(execution: ConversationExecution?) {
    if (execution == null || !execution.external) return
    val context = LocalContext.current
    val engine = remember(context) { EngineAssembly.getInstance(context) }
    val confirmation by engine.tools.confirmation.collectAsStateWithLifecycle()
    val all by engine.externalTurnRunner.activityByChat.collectAsStateWithLifecycle()
    val run = all[execution.chatId]
    val search = run?.items?.lastOrNull { it.kind == EngineItemKind.WEB_SEARCH }
    val proposals by engine.patchProposalRepository.allProposals.collectAsStateWithLifecycle()
    val pending = proposals.count { it.chatId == execution.chatId && it.state == PatchProposalState.PENDING_REVIEW }
    val caption = when {
        run?.queued == true -> stringResource(R.string.ex_queued)
        pending > 0 -> stringResource(R.string.ex_pending, pending)
        run?.errorCode == "USAGE_LIMIT" -> stringResource(R.string.ex_limit)
        run?.errorCode == "CODE_HOST_FAILED" -> stringResource(R.string.ex_host_update)
        run?.errorCode == "CODEX_AUTH_FAILED" -> stringResource(R.string.ex_account)
        run?.errorCode == "USAGE_STORAGE_FAILED" -> stringResource(R.string.ex_unavailable)
        run?.errorCode != null -> stringResource(R.string.engine_failed)
        search != null && run.phase.isTerminal.not() -> stringResource(
            if (search.state == "COMPLETED") R.string.ex_searched else R.string.ex_searching) + " · " + search.summary
        else -> null
    }
    if (caption != null) Text(caption, Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    confirmation?.takeIf { it.chatId == execution.chatId }?.let { item ->
        val deny = { engine.tools.decide(item.id, false) }
        AlertDialog(onDismissRequest = deny,
            title = { Text(stringResource(if (item.billing == null) R.string.ex_ask_notes else R.string.ex_ask_image)) },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (item.billing == null) stringResource(R.string.ex_notes_notice)
                        else stringResource(R.string.ex_cost, item.billing, CodexImageGeneration.MODEL))
                    Text(item.preview, style = MaterialTheme.typography.bodyLarge)
                }
            }, confirmButton = {
                Button(onClick = { engine.tools.decide(item.id, true) }) {
                    Text(stringResource(if (item.billing == null) R.string.ex_once else R.string.ex_pay))
                }
            }, dismissButton = { TextButton(onClick = deny) { Text(stringResource(R.string.ex_deny)) } })
    }
}

@Composable
internal fun ToolAccessPanel(
    execution: ConversationExecution, epoch: Long, access: ToolAccess, update: (ToolAccess) -> Unit,
) {
    val context = LocalContext.current
    val engine = remember(context) { EngineAssembly.getInstance(context) }
    var expanded by remember { mutableStateOf(false) }
    val proposals by engine.patchProposalRepository.allProposals.collectAsStateWithLifecycle()
    val hasReview = proposals.any { it.chatId == execution.chatId && it.state == PatchProposalState.PENDING_REVIEW }
    HorizontalDivider()
    TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(if (expanded) R.string.ex_fold_tools else R.string.ex_open_tools, access.groups.size))
    }
    if (expanded) {
        Text(stringResource(R.string.ex_tools_note), style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.ex_notes), Modifier.weight(1f))
            Switch(checked = "memory" in access.groups, onCheckedChange = {
                update(access.copy(groups = if (it) access.groups + "memory" else access.groups - "memory"))
            })
        }
        ImageOptions(engine, execution.chatId, access, update)
        FileSelection(engine, execution, epoch, access, update)
    }
    if (hasReview || expanded) ReviewPanel(engine, execution.chatId)
}

@Composable
private fun FileSelection(engine: EngineAssembly, execution: ConversationExecution, epoch: Long,
                          access: ToolAccess, update: (ToolAccess) -> Unit) {
    val root = execution.workspace
    val scope = rememberCoroutineScope()
    val store = engine.workspaceGrantStore
    val grant = access.grant?.let(store::getValidGrant)
    var paths by remember(root) { mutableStateOf(grant?.files.orEmpty().joinToString("\n") { it.relativePath }) }
    var problem by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    Text(stringResource(R.string.ex_files), style = MaterialTheme.typography.titleSmall)
    if (grant != null) {
        Text(grant.files.joinToString("\n") { it.relativePath }, style = MaterialTheme.typography.bodySmall)
    }
    if (access.grant != null) {
        if (grant == null) Text(stringResource(R.string.ex_expired), color = MaterialTheme.colorScheme.error)
        TextButton(onClick = {
            access.grant.let(store::revokeGrant)
            engine.patchProposalRepository.expireForChat(execution.chatId)
            update(access.copy(groups = access.groups - "files", grant = null))
        }) { Text(stringResource(R.string.ex_revoke)) }
    }
    if (root.isNullOrBlank() || !File(root).isAbsolute) {
        Text(stringResource(R.string.ex_project), style = MaterialTheme.typography.bodySmall)
        return
    }
    Text(File(root).name, style = MaterialTheme.typography.labelLarge)
    Text(stringResource(R.string.ex_file_notice), style = MaterialTheme.typography.bodySmall)
    OutlinedTextField(paths, { if (it.length < 4096) paths = it }, Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.ex_paths)) }, maxLines = 5, placeholder = { Text("src/Main.kt") })
    if (problem) Text(stringResource(R.string.ex_excluded), color = MaterialTheme.colorScheme.error)
    OutlinedButton(enabled = !busy && execution.editable && paths.isNotBlank(), onClick = {
        val selection = paths.lines().map(String::trim).filter(String::isNotBlank).distinct()
        busy = true
        scope.launch {
            val record = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(root)
                    require(dir.isDirectory && selection.size in 1..32)
                    val created = store.createGrant(execution.chatId, dir, dir.name, selection, epoch, execution.choice.revision)
                    if (created.files.size != selection.size) {
                        store.revokeGrant(created.grantId)
                        error("DENIED")
                    }
                    created
                }.getOrNull()
            }
            busy = false
            problem = record == null
            if (record != null) update(access.copy(groups = access.groups + "files", grant = record.grantId))
        }
    }) { Text(stringResource(R.string.ex_select_files)) }
}

@Composable
private fun ReviewPanel(engine: EngineAssembly, id: String) {
    val repo = engine.patchProposalRepository
    val all by repo.allProposals.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    all.filter { it.chatId == id && it.state in setOf(PatchProposalState.APPLIED, PatchProposalState.PENDING_REVIEW) }
        .forEach { proposal -> key(proposal.proposalId) {
            var busy by remember { mutableStateOf(false) }
            var expanded by remember { mutableStateOf(false) }
            TextButton(onClick = { expanded = !expanded }) {
                Text("${proposal.relativePath}   +${proposal.addedLines}  −${proposal.removedLines}")
            }
            if (expanded) {
                Text(proposal.explanation)
                Text(proposal.unifiedDiff, Modifier.fillMaxWidth().heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()), fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall)
                val applied = proposal.state == PatchProposalState.APPLIED
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!applied) TextButton(enabled = !busy, onClick = { repo.reject(proposal.proposalId) }) {
                        Text(stringResource(R.string.ex_deny))
                    }
                    Button(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                if (applied) repo.undoApplied(proposal.proposalId) else repo.approveAndApply(
                                    proposal.proposalId, proposal.baseDigest, proposal.targetDigest, proposal.grantEpoch)
                            }
                            busy = false
                            Toast.makeText(context, if (result is WritebackResult.Applied) R.string.ex_done
                                else R.string.ex_conflict, Toast.LENGTH_LONG).show()
                        }
                    }) { Text(stringResource(if (applied) R.string.ex_undo else R.string.ex_write)) }
                }
            }
        } }
}

@Composable
private fun ImageOptions(engine: EngineAssembly, id: String, access: ToolAccess, update: (ToolAccess) -> Unit) {
    val context = LocalContext.current
    val manager = remember(context) { ModelConfigManager(context.applicationContext) }
    val configs by manager.configSummariesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val official = configs.filter { CodexImageGeneration.official(it.apiProviderType.name, it.apiEndpoint) }
    Text(stringResource(R.string.ex_images), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.ex_image_notice), style = MaterialTheme.typography.bodySmall)
    if (official.isEmpty()) Text(stringResource(R.string.ex_need_key), style = MaterialTheme.typography.bodySmall)
    official.forEach { config ->
        FilterChip(selected = access.config == config.id, onClick = {
            update(if (access.config == config.id) access.copy(config = null, groups = access.groups - "image")
                else access.copy(config = config.id, groups = access.groups + "image"))
        }, label = { Text(config.name) })
    }
    val images = engine.tools.images
    val revision by images.revision.collectAsStateWithLifecycle()
    val gallery by produceState<List<File>>(emptyList(), id, revision) {
        value = withContext(Dispatchers.IO) { images.gallery(id) }
    }
    if (gallery.isEmpty()) return
    var index by remember(gallery) { mutableIntStateOf(0) }
    val file = gallery.getOrNull(index) ?: return
    val preview by produceState<android.graphics.Bitmap?>(null, file) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.path) }
    }
    preview?.let { Image(it.asImageBitmap(), stringResource(R.string.ex_images), Modifier.fillMaxWidth().heightIn(max = 320.dp)) }
    val scope = rememberCoroutineScope()
    val save = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    requireNotNull(context.contentResolver.openOutputStream(uri)).use { out ->
                        file.inputStream().use { it.copyTo(out) }
                    }
                }.isSuccess
            }
            Toast.makeText(context, if (ok) R.string.ex_done else R.string.ex_save_failed, Toast.LENGTH_SHORT).show()
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(enabled = index > 0, onClick = { index-- }) { Text("‹") }
        Text("${index + 1} / ${gallery.size}")
        TextButton(enabled = index < gallery.lastIndex, onClick = { index++ }) { Text("›") }
        TextButton(onClick = { save.launch("Kiyori.png") }) { Text(stringResource(R.string.ex_export)) }
    }
}
