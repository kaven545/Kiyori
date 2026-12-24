package com.kiyori.feature.settings.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Store
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.PromptTag
import com.ai.assistance.operit.data.model.TagType
import com.kiyori.data.preferences.PromptTagManager
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import com.kiyori.ui.components.settings.rememberPromptEditorState
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagTab(
    tags: List<PromptTag>,
    search: @Composable (String, (String) -> Unit) -> Unit,
    emptyResults: @Composable (() -> Unit) -> Unit,
    onAddTag: () -> Unit,
    onEditTag: (PromptTag) -> Unit,
    onDeleteTag: (PromptTag) -> Unit,
    onImportTags: () -> Unit,
    onExportTags: () -> Unit,
    isImporting: Boolean,
    isExporting: Boolean,
    onNavigateToMarket: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val sortedTags = remember(query, tags) {
        val term = query.trim()
        tags.filter {
            it.name.contains(term, ignoreCase = true) ||
                it.description.contains(term, ignoreCase = true) ||
                it.promptContent.contains(term, ignoreCase = true)
        }.sortedBy { it.name.lowercase(Locale.ROOT) }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                search(query) { query = it }
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Button(
                        onClick = onAddTag,
                        shape = KiyoriUiShapes.control,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.create_new_tag), style = MaterialTheme.typography.bodyMedium)
                    }
                    OutlinedButton(
                        onClick = onImportTags,
                        enabled = !isImporting && !isExporting,
                        shape = KiyoriUiShapes.control,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Outlined.FileDownload, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.import_action), style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(
                        onClick = onExportTags,
                        enabled = !isImporting && !isExporting,
                        shape = KiyoriUiShapes.control,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.export), style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(
                        onClick = onNavigateToMarket,
                        enabled = !isImporting && !isExporting,
                        shape = KiyoriUiShapes.control,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Default.Store, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.tag_market), style = MaterialTheme.typography.bodySmall)
                    }
                }

                if (isImporting || isExporting) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                        )
                        Text(
                            text = stringResource(R.string.processing),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (sortedTags.isEmpty() && query.isNotBlank()) {
            item { emptyResults { query = "" } }
        }
        if (sortedTags.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.tags),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                )
            }

            items(sortedTags, key = { it.id }) { tag ->
                TagItem(
                    tag = tag,
                    onEdit = { onEditTag(tag) },
                    onDelete = { onDeleteTag(tag) },
                )
            }
        }
    }
}

@Composable
private fun TagItem(
    tag: PromptTag,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    KiyoriSettingsGroupCard(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = tag.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                )
                if (tag.description.isNotBlank()) {
                    Text(
                        text = tag.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (tag.promptContent.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.content_preview, tag.promptContent.take(50)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.edit), modifier = Modifier.size(18.dp))
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.delete), modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TagDialog(
    tag: PromptTag,
    onDismiss: () -> Unit,
    onSave: (PromptTag) -> Unit,
    busy: Boolean = false,
    operationError: String? = null,
) {
    val dialogScrollState =
        rememberSaveable(tag.id, saver = ScrollState.Saver) { ScrollState(0) }
    val nameEditor = rememberPromptEditorState(tag.id, "name", tag.name)
    val descriptionEditor = rememberPromptEditorState(tag.id, "description", tag.description)
    val promptEditor = rememberPromptEditorState(tag.id, "promptContent", tag.promptContent)

    KiyoriAlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = {
            Text(
                if (tag.id.isEmpty()) stringResource(R.string.create_tag) else stringResource(R.string.edit_tag),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(dialogScrollState),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                operationError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                OutlinedTextField(
                    enabled = !busy,
                    state = nameEditor.textFieldState,
                    scrollState = nameEditor.scrollState,
                    label = { Text(stringResource(R.string.tag_name)) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = KiyoriUiShapes.field,
                    colors = kiyoriSettingsOutlinedTextFieldColors(),
                )

                OutlinedTextField(
                    enabled = !busy,
                    state = descriptionEditor.textFieldState,
                    scrollState = descriptionEditor.scrollState,
                    label = { Text(stringResource(R.string.description_optional)) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = KiyoriUiShapes.field,
                    colors = kiyoriSettingsOutlinedTextFieldColors(),
                )

                OutlinedTextField(
                    enabled = !busy,
                    state = promptEditor.textFieldState,
                    scrollState = promptEditor.scrollState,
                    label = { Text(stringResource(R.string.prompt_content)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 280.dp),
                    lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 4, maxHeightInLines = 12),
                    shape = KiyoriUiShapes.field,
                    colors = kiyoriSettingsOutlinedTextFieldColors(),
                )
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && nameEditor.text.isNotBlank(),
                shape = KiyoriUiShapes.control,
                onClick = {
                    onSave(
                        tag.copy(
                            name = nameEditor.text.trim(),
                            description = descriptionEditor.text,
                            promptContent = promptEditor.text,
                            tagType = tag.tagType,
                        )
                    )
                },
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

internal data class PromptTagImportSummary(
    val createdCount: Int,
    val updatedCount: Int,
    val skippedCount: Int,
)

internal fun buildPromptTagExportJson(tags: List<PromptTag>): String {
    val tagsArray = JSONArray()
    tags.forEach { tag ->
        tagsArray.put(
            JSONObject().apply {
                put("name", tag.name)
                put("description", tag.description)
                put("promptContent", tag.promptContent)
                put("tagType", tag.tagType.name)
            }
        )
    }

    return JSONObject().apply {
        put("format", "operit_prompt_tags")
        put("version", 1)
        put("exportedAt", System.currentTimeMillis())
        put("tags", tagsArray)
    }.toString(2)
}

internal suspend fun importPromptTagsFromJsonContent(
    jsonContent: String,
    promptTagManager: PromptTagManager,
): PromptTagImportSummary {
    val root = JSONObject(jsonContent)
    val format = root.optString("format")
    if (format.isNotBlank() && format != "operit_prompt_tags") {
        throw IllegalArgumentException("invalid format")
    }

    val tagsArray = root.optJSONArray("tags")
        ?: throw IllegalArgumentException("missing tags array")

    val existingCustomTagsByName = promptTagManager.getAllTags()
        .associateBy(
            keySelector = { it.name.trim().lowercase(Locale.ROOT) },
            valueTransform = { it.id },
        )
        .toMutableMap()

    var createdCount = 0
    var updatedCount = 0
    var skippedCount = 0

    for (i in 0 until tagsArray.length()) {
        val obj = tagsArray.optJSONObject(i)
        if (obj == null) {
            skippedCount++
            continue
        }

        val name = obj.optString("name").trim()
        if (name.isBlank()) {
            skippedCount++
            continue
        }

        val description = obj.optString("description")
        val promptContent = obj.optString("promptContent")
        val tagType = runCatching {
            TagType.valueOf(obj.optString("tagType", TagType.CUSTOM.name))
        }.getOrDefault(TagType.CUSTOM)
        val nameKey = name.lowercase(Locale.ROOT)
        val existingTagId = existingCustomTagsByName[nameKey]

        if (existingTagId != null) {
            promptTagManager.updatePromptTag(
                id = existingTagId,
                name = name,
                description = description,
                promptContent = promptContent,
                tagType = tagType,
            )
            updatedCount++
        } else {
            val newId = promptTagManager.createPromptTag(
                name = name,
                description = description,
                promptContent = promptContent,
                tagType = tagType,
            )
            existingCustomTagsByName[nameKey] = newId
            createdCount++
        }
    }

    return PromptTagImportSummary(
        createdCount = createdCount,
        updatedCount = updatedCount,
        skippedCount = skippedCount,
    )
}
