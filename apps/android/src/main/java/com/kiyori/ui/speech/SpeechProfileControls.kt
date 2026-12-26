package com.kiyori.ui.speech

import com.kiyori.ui.components.KiyoriMenuItem
import com.kiyori.ui.components.KiyoriPopupMenu
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.ui.components.settings.workspace.AssistantInlineBanner
import com.kiyori.ui.components.settings.workspace.AssistantStatusPill
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard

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
    val colors = LocalKiyoriSettingsColors.current
    val selected = options.firstOrNull { it.first == activeId }
    if (selected == null) {
        KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(
                    text = stringResource(R.string.speech_stt_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.secondaryText,
                )
            }
        }
        return
    }
    var deleting by remember { mutableStateOf(false) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }

    KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = Icons.Outlined.Tune,
                    tone = KiyoriSemanticTone.PURPLE,
                    contentDescription = null,
                    containerSize = 34.dp,
                    iconSize = 18.dp,
                    toneIsAuthoritative = true,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.ki_voice_active),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primaryText,
                    )
                }
                if (creating) {
                    AssistantStatusPill(
                        text = stringResource(R.string.ki_voice_new_draft),
                        tone = KiyoriSemanticTone.BLUE,
                    )
                }
            }
            SpeechProfileDropdown(selected.second, enabled, options, activeId) { id ->
                if (id != activeId) onSelect(id)
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(enabled = enabled, onClick = onNew) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.ki_voice_create))
                }
                if (options.size > 1) {
                    Box {
                        TextButton(
                            enabled = enabled,
                            onClick = { deleting = true },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.ki_voice_delete_others))
                        }
                        KiyoriPopupMenu(deleting && enabled, onDismissRequest = { deleting = false }) {
                            options.filterNot { it.first == activeId }.forEach { (id, name) ->
                                KiyoriMenuItem(text = { Text(name) }, onClick = {
                                    deleting = false
                                    deleteId = id
                                })
                            }
                        }
                    }
                }
            }
            if (conflict || creating) {
                Box(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
                    AssistantInlineBanner(
                        message = stringResource(if (conflict) R.string.ki_voice_conflict else R.string.ki_voice_draft),
                        tone = if (conflict) KiyoriSemanticTone.RED else KiyoriSemanticTone.BLUE,
                        actionLabel = if (conflict) stringResource(R.string.ki_voice_revert) else null,
                        onAction = if (conflict && enabled) onDiscard else null,
                    )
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
