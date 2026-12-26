package com.kiyori.feature.knowledge.screens.dialogs

import com.kiyori.ui.components.KiyoriExposedDropdownMenu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.ai.assistance.operit.data.model.MemoryDiaryPolicy
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.knowledge.screens.diaryPhaseLabel
import com.kiyori.feature.knowledge.screens.memoryCategoryLabel
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditMemoryDialog(
    memory: Memory?,
    allFolderPaths: List<String>,
    isSaving: Boolean = false,
    error: String? = null,
    initialFolderPath: String = "",
    libraryKind: String = MemoryLibraryPolicy.MEMORY,
    onDismiss: () -> Unit,
    onSave: (
        memory: Memory?,
        title: String,
        content: String,
        contentType: String,
        source: String,
        credibility: Float,
        importance: Float,
        folderPath: String,
        tags: List<String>,
        category: String,
        diaryPhase: String,
        pinned: Boolean,
        validFromMs: Long?,
        validUntilMs: Long?,
        clearValidFrom: Boolean,
        clearValidUntil: Boolean,
    ) -> Unit
) {
    // 日记的新建与编辑是两种动作：新建写的是开篇，编辑改的是已经发生过的记录。
    val diary = libraryKind == MemoryLibraryPolicy.DIARY || (memory != null && MemoryLibraryPolicy.kind(memory) == MemoryLibraryPolicy.DIARY)
    val currentLocale = LocalConfiguration.current.locales[0]
    val defaultFolder = initialFolderPath
    val initialCog = remember(memory?.id, memory?.updatedAt?.time) {
        memory?.let(MemoryCognitivePolicy::read) ?: MemoryCognitivePolicy.Snapshot()
    }
    val initialValidFromText = remember(initialCog) { initialCog.validFromMs?.let(MemoryCognitivePolicy::formatDate).orEmpty() }
    val initialValidUntilText = remember(initialCog) { initialCog.validUntilMs?.let(MemoryCognitivePolicy::formatDate).orEmpty() }

    var category by rememberSaveable(memory?.id) { mutableStateOf(memory?.let(MemoryLibraryPolicy::category) ?: "other") }
    var title by rememberSaveable(memory?.id) { mutableStateOf(memory?.title ?: "") }
    var content by rememberSaveable(memory?.id) { mutableStateOf(memory?.content ?: "") }
    var contentType by rememberSaveable(memory?.id) { mutableStateOf(memory?.contentType ?: "text/plain") }
    val initialSource = memory?.source?.takeUnless { it == "user_input" }.orEmpty()
    var source by rememberSaveable(memory?.id) { mutableStateOf(initialSource) }
    var credibility by rememberSaveable(memory?.id) { mutableFloatStateOf(memory?.credibility ?: 0.8f) }
    var importance by rememberSaveable(memory?.id) { mutableFloatStateOf(memory?.importance ?: 0.5f) }
    var folderPath by rememberSaveable(memory?.id) { mutableStateOf(memory?.folderPath ?: defaultFolder) }
    var tags by rememberSaveable(memory?.id) { mutableStateOf(memory?.tags?.map { it.name } ?: emptyList<String>()) }
    var tagDraft by rememberSaveable(memory?.id) { mutableStateOf("") }
    var diaryPhase by rememberSaveable(memory?.id) { mutableStateOf(MemoryDiaryPolicy.PLAN) }
    var pinned by rememberSaveable(memory?.id) { mutableStateOf(initialCog.pinned) }
    var validFromText by rememberSaveable(memory?.id) { mutableStateOf(initialValidFromText) }
    var validUntilText by rememberSaveable(memory?.id) { mutableStateOf(initialValidUntilText) }

    var showAdvanced by rememberSaveable { mutableStateOf(initialCog.validFromMs != null || initialCog.validUntilMs != null) }
    var showDiscard by remember { mutableStateOf(false) }

    val parsedValidFrom = remember(validFromText) { MemoryCognitivePolicy.parseTemporalBound(validFromText, isEnd = false) }
    val parsedValidUntil = remember(validUntilText) { MemoryCognitivePolicy.parseTemporalBound(validUntilText, isEnd = true) }
    val temporalInvalid = (validFromText.isNotBlank() && parsedValidFrom == null) ||
        (validUntilText.isNotBlank() && parsedValidUntil == null) ||
        (parsedValidFrom != null && parsedValidUntil != null && parsedValidFrom > parsedValidUntil)

    val dirty = title != (memory?.title ?: "") || content != (memory?.content ?: "") ||
        contentType != (memory?.contentType ?: "text/plain") || source != initialSource ||
        category != (memory?.let(MemoryLibraryPolicy::category) ?: "other") ||
        folderPath != (memory?.folderPath ?: defaultFolder) || credibility != (memory?.credibility ?: 0.8f) ||
        importance != (memory?.importance ?: 0.5f) || tags != (memory?.tags?.map { it.name } ?: emptyList<String>()) ||
        tagDraft.isNotBlank() || pinned != initialCog.pinned ||
        validFromText != initialValidFromText || validUntilText != initialValidUntilText

    if (showDiscard) {
        KiyoriAlertDialog(
            onDismissRequest = { showDiscard = false },
            title = { Text(stringResource(R.string.library_discard_title)) },
            text = { Text(stringResource(R.string.library_discard_message)) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.library_discard)) } },
            dismissButton = { TextButton(onClick = { showDiscard = false }) { Text(stringResource(R.string.library_keep_editing)) } }
        )
    }

    fun applyDurationDays(days: Int?) {
        if (days == null) {
            validFromText = ""
            validUntilText = ""
        } else {
            val now = Calendar.getInstance()
            val until = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, days) }
            validFromText = MemoryCognitivePolicy.formatDate(now.timeInMillis)
            validUntilText = MemoryCognitivePolicy.formatDate(until.timeInMillis)
        }
    }

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        confirmDismiss = {
            if (isSaving) false else if (dirty) { showDiscard = true; false } else true
        },
    ) { dismiss ->
        KiyoriDrawerScaffold(
            title = stringResource(when {
                memory != null && diary -> R.string.library_diary_edit_full
                memory != null -> R.string.memory_edit_memory
                libraryKind == MemoryLibraryPolicy.KNOWLEDGE -> R.string.library_new_note
                libraryKind == MemoryLibraryPolicy.DIARY -> R.string.library_new_diary
                else -> R.string.library_new_memory
            }),
            onClose = dismiss,
            footer = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = dismiss, enabled = !isSaving) {
                        Text(stringResource(R.string.memory_cancel))
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        enabled = !isSaving && title.isNotBlank() && content.isNotBlank() && !temporalInvalid,
                        onClick = {
                            onSave(
                                memory,
                                title,
                                content,
                                contentType,
                                source.trim().ifBlank { "user_input" },
                                credibility,
                                importance,
                                folderPath,
                                (tags + tagDraft.trim()).filter { it.isNotBlank() }.distinct(),
                                category,
                                diaryPhase,
                                pinned,
                                parsedValidFrom,
                                parsedValidUntil,
                                validFromText.isBlank() && initialCog.validFromMs != null,
                                validUntilText.isBlank() && initialCog.validUntilMs != null,
                            )
                        }
                    ) {
                        Text(stringResource(if (isSaving) R.string.library_saving else R.string.memory_save))
                    }
                }
            },
        ) {
            KiyoriCompactTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(stringResource(R.string.memory_title)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !isSaving,
                shape = KiyoriUiShapes.field,
            )
            KiyoriCompactTextField(
                value = content,
                onValueChange = { content = it },
                label = { Text(stringResource(if (diary && memory == null) R.string.library_diary_preface else R.string.memory_content)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 280.dp),
                enabled = !isSaving && memory?.isDocumentNode != true,
                shape = KiyoriUiShapes.field,
            )
            if (diary) Text(
                stringResource(if (memory == null) R.string.library_diary_new_hint else R.string.library_diary_edit_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (diary && memory == null) {
                Text(stringResource(R.string.library_diary_phase), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MemoryDiaryPolicy.appendablePhases.forEach { value ->
                        com.kiyori.ui.components.KiyoriCapsuleChip(
                            label = diaryPhaseLabel(value),
                            selected = diaryPhase == value,
                            onClick = { diaryPhase = value },
                            enabled = !isSaving,
                            compact = true,
                        )
                    }
                }
            }
            if (!diary) {
                Text(stringResource(R.string.library_category), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MemoryLibraryPolicy.categories.forEach { value ->
                        com.kiyori.ui.components.KiyoriCapsuleChip(
                            label = memoryCategoryLabel(value),
                            selected = category == value,
                            onClick = { category = value },
                            enabled = !isSaving,
                            compact = true,
                        )
                    }
                }
            }

            // 核心置顶锚点卡片
            com.kiyori.ui.components.KiyoriGlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        Icons.Outlined.PushPin,
                        null,
                        Modifier.size(20.dp),
                        tint = if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.library_pin_action), style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource(R.string.library_pin_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    com.kiyori.ui.components.KiyoriSwitch(checked = pinned, onCheckedChange = { pinned = it }, enabled = !isSaving)
                }
            }

            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            FolderSelector(
                allFolderPaths = allFolderPaths,
                isSaving = isSaving,
                selectedPath = folderPath,
                onPathSelected = { folderPath = it }
            )
            TagsEditor(
                tags = tags,
                enabled = !isSaving,
                newTagText = tagDraft,
                onDraftChange = { tagDraft = it },
                onTagsChanged = { tags = it }
            )
            KiyoriCompactTextField(
                value = source,
                onValueChange = { source = it },
                label = { Text(stringResource(R.string.memory_source)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !isSaving,
                shape = KiyoriUiShapes.field,
            )
            TextButton(onClick = { showAdvanced = !showAdvanced }) {
                Text(stringResource(R.string.library_advanced))
                Spacer(Modifier.width(8.dp))
                Icon(if (showAdvanced) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
            }
            if (showAdvanced) {
                Text(stringResource(R.string.library_temporal_section), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    com.kiyori.ui.components.KiyoriCapsuleChip(
                        label = stringResource(R.string.library_temporal_permanent),
                        selected = validFromText.isBlank() && validUntilText.isBlank(),
                        onClick = { applyDurationDays(null) },
                        enabled = !isSaving,
                        compact = true,
                    )
                    com.kiyori.ui.components.KiyoriCapsuleChip(
                        label = stringResource(R.string.library_temporal_7d),
                        selected = false,
                        onClick = { applyDurationDays(7) },
                        enabled = !isSaving,
                        compact = true,
                    )
                    com.kiyori.ui.components.KiyoriCapsuleChip(
                        label = stringResource(R.string.library_temporal_30d),
                        selected = false,
                        onClick = { applyDurationDays(30) },
                        enabled = !isSaving,
                        compact = true,
                    )
                    com.kiyori.ui.components.KiyoriCapsuleChip(
                        label = stringResource(R.string.library_temporal_90d),
                        selected = false,
                        onClick = { applyDurationDays(90) },
                        enabled = !isSaving,
                        compact = true,
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KiyoriCompactTextField(
                        value = validFromText,
                        onValueChange = { validFromText = it },
                        label = { Text(stringResource(R.string.library_temporal_valid_from)) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        enabled = !isSaving,
                        isError = validFromText.isNotBlank() && parsedValidFrom == null,
                        shape = KiyoriUiShapes.field,
                    )
                    KiyoriCompactTextField(
                        value = validUntilText,
                        onValueChange = { validUntilText = it },
                        label = { Text(stringResource(R.string.library_temporal_valid_until)) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        enabled = !isSaving,
                        isError = (validUntilText.isNotBlank() && parsedValidUntil == null) ||
                            (parsedValidFrom != null && parsedValidUntil != null && parsedValidFrom > parsedValidUntil),
                        shape = KiyoriUiShapes.field,
                    )
                }

                Text("${stringResource(R.string.memory_credibility)}: ${String.format(currentLocale, "%.2f", credibility)}")
                com.kiyori.ui.components.KiyoriSlider(
                    value = credibility,
                    onValueChange = { credibility = it },
                    enabled = !isSaving,
                    valueRange = 0f..1f
                )
                Text("${stringResource(R.string.memory_importance)}: ${String.format(currentLocale, "%.2f", importance)}")
                com.kiyori.ui.components.KiyoriSlider(
                    value = importance,
                    onValueChange = { importance = it },
                    enabled = !isSaving,
                    valueRange = 0f..1f
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FolderSelector(
    allFolderPaths: List<String>,
    isSaving: Boolean = false,
    selectedPath: String,
    onPathSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (!isSaving) expanded = !expanded }
    ) {
        KiyoriCompactTextField(
            value = selectedPath,
            onValueChange = onPathSelected,
            readOnly = false,
            enabled = !isSaving,
            label = { Text(stringResource(R.string.memory_folder_label2)) },
            placeholder = { Text(stringResource(R.string.library_folder_root)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable),
            shape = KiyoriUiShapes.field,
        )
        KiyoriExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            com.kiyori.ui.components.KiyoriMenuItem(
                text = { Text(stringResource(R.string.library_folder_root)) },
                onClick = { onPathSelected(""); expanded = false }
            )
            allFolderPaths.forEach { path ->
                com.kiyori.ui.components.KiyoriMenuItem(
                    text = { Text(path) },
                    onClick = {
                        onPathSelected(path)
                        expanded = false
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagsEditor(
    tags: List<String>,
    enabled: Boolean,
    newTagText: String,
    onDraftChange: (String) -> Unit,
    onTagsChanged: (List<String>) -> Unit
) {
    val keyboardController = LocalSoftwareKeyboardController.current

    Column {
        Text(stringResource(R.string.memory_tags), style = MaterialTheme.typography.labelLarge)
        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            tags.forEach { tag ->
                InputChip(
                    enabled = enabled,
                    selected = false,
                    onClick = { onTagsChanged(tags - tag) },
                    label = { Text(tag) },
                    trailingIcon = { Icon(Icons.Default.Cancel, stringResource(R.string.library_remove_filter), Modifier.size(18.dp)) }
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        KiyoriCompactTextField(
            value = newTagText,
            onValueChange = onDraftChange,
            enabled = enabled,
            placeholder = { Text(stringResource(R.string.memory_add_tag_hint)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = KiyoriUiShapes.field,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                if (enabled && newTagText.isNotBlank() && newTagText !in tags) {
                    onTagsChanged((tags + newTagText.trim()).distinct())
                    onDraftChange("")
                }
                keyboardController?.hide()
            }),
            trailingIcon = {
                IconButton(enabled = enabled, onClick = {
                    if (enabled && newTagText.isNotBlank() && newTagText !in tags) {
                        onTagsChanged((tags + newTagText.trim()).distinct())
                        onDraftChange("")
                    }
                }) {
                    Icon(Icons.Outlined.Add, contentDescription = stringResource(R.string.memory_add_tag_hint))
                }
            }
        )
    }
}
