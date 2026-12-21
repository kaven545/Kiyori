package com.kiyori.ui.speech

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriConfirmDialog

/** Selection always names the persisted profile. The editor may be showing a different draft. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SpeechProfileControls(
    activeId: String?,
    options: List<Pair<String, String>>,
    enabled: Boolean,
    creating: Boolean,
    conflict: Boolean,
    onNew: () -> Unit,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
    onDiscard: () -> Unit,
) {
    val selected = options.firstOrNull { it.first == activeId }
    if (selected == null) {
        Text(stringResource(R.string.speech_stt_loading))
        return
    }
    var deleting by remember { mutableStateOf(false) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.ki_voice_active),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        TextButton(enabled = enabled, onClick = onNew) { Text(stringResource(R.string.ki_voice_create)) }
        if (options.size > 1) {
            Box {
                TextButton(enabled = enabled, onClick = { deleting = true }) {
                    Text(stringResource(R.string.ki_voice_delete_others))
                }
                DropdownMenu(deleting && enabled, onDismissRequest = { deleting = false }) {
                    options.filterNot { it.first == activeId }.forEach { (id, name) ->
                        DropdownMenuItem(text = { Text(name) }, onClick = {
                            deleting = false
                            deleteId = id
                        })
                    }
                }
            }
        }
    }
    SpeechProfileDropdown(selected.second, enabled, options, activeId) { id ->
        if (id != activeId) onSelect(id)
    }
    if (conflict || creating) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(if (conflict) R.string.ki_voice_conflict else R.string.ki_voice_draft),
                style = MaterialTheme.typography.bodyMedium,
                color = if (conflict) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (conflict) {
                OutlinedButton(onClick = onDiscard, enabled = enabled, shape = KiyoriUiShapes.control) {
                    Text(stringResource(R.string.ki_voice_revert))
                }
            }
        }
    }
    options.firstOrNull { it.first == deleteId && it.first != activeId }?.let { candidate ->
        KiyoriConfirmDialog(
            title = stringResource(R.string.ki_voice_delete_title),
            message = stringResource(R.string.ki_voice_delete_detail, candidate.second),
            confirmText = stringResource(R.string.ki_voice_delete),
            dismissText = stringResource(android.R.string.cancel),
            destructive = true,
            busy = !enabled,
            onConfirm = { deleteId = null; onDelete(candidate.first) },
            onDismiss = { deleteId = null },
        )
    }
    LaunchedEffect(options, activeId) {
        if (deleteId == activeId || options.none { it.first == deleteId }) deleteId = null
    }
}
