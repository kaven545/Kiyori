package com.kiyori.feature.knowledge.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddLink
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PauseCircleOutline
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.CloudEmbeddingConfig
import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.kiyori.data.repository.MemoryRepository
import com.kiyori.data.repository.MemorySpaceInsights
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriConfirmDialog
import java.text.SimpleDateFormat
import kotlin.math.roundToInt

@Composable
internal fun memoryOriginLabel(origin: String): String = stringResource(
    when (origin) {
        MemoryCognitivePolicy.ORIGIN_USER_CONFIRMED -> R.string.library_origin_user_confirmed
        MemoryCognitivePolicy.ORIGIN_CHAT_EXTRACTED -> R.string.library_origin_chat_extracted
        MemoryCognitivePolicy.ORIGIN_AI_CREATED -> R.string.library_origin_ai_created
        MemoryCognitivePolicy.ORIGIN_DOCUMENT_IMPORT -> R.string.library_origin_document_import
        MemoryCognitivePolicy.ORIGIN_MERGED -> R.string.library_origin_merged
        else -> R.string.library_origin_user_manual
    }
)

/**
 * 统一的记忆详情检查器正文：
 * - 在窄屏手机上由 `MemoryInfoDialog` 承载
 * - 在平板/折叠屏/宽屏（>= 720dp）上直接常驻右侧详情栏，列表与详情同屏联动
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MemoryDetailInspectorContent(
    memory: Memory,
    isSaving: Boolean,
    error: String?,
    cloudConfig: CloudEmbeddingConfig,
    neighbors: List<MemoryRepository.MemoryNeighborLink>,
    supersedesMemory: Memory?,
    supersededByMemory: Memory?,
    decayHalfLifeDays: Int,
    showCloseButton: Boolean,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onArchive: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleAiEnabled: () -> Unit,
    onReinforce: () -> Unit,
    onAddLink: () -> Unit,
    onMoveFolder: () -> Unit,
    onOpenNeighbor: (Memory) -> Unit,
    onDeleteLink: (Long) -> Unit,
    onCopiedFeedback: (String) -> Unit,
) {
    var confirmDelete by remember(memory.id) { mutableStateOf(false) }
    var menu by remember(memory.id) { mutableStateOf(false) }
    var showTechMeta by remember(memory.id) { mutableStateOf(false) }
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val dateFormat = remember(locale) { SimpleDateFormat("yyyy-MM-dd HH:mm", locale) }
    val cog = remember(memory, memory.updatedAt.time, memory.lastAccessedAt.time) { MemoryCognitivePolicy.read(memory) }
    val activation = remember(memory, cog, decayHalfLifeDays) {
        MemoryCognitivePolicy.computeActivation(memory, halfLifeDays = decayHalfLifeDays, snapshot = cog)
    }
    val temporalStatus = remember(cog) { cog.temporalStatus() }
    val origin = remember(memory, cog) { MemoryCognitivePolicy.inferOrigin(memory, cog) }
    val copiedLabel = stringResource(R.string.library_copied)

    fun copyToClipboard(label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        onCopiedFeedback(copiedLabel)
    }

    Column(Modifier.fillMaxSize()) {
        // 顶栏：类型徽标 + 置顶/版本标签 + 快捷操作
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = memoryKindLabel(MemoryLibraryPolicy.kind(memory)),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            if (cog.pinned) {
                Surface(shape = KiyoriUiShapes.pill, color = MaterialTheme.colorScheme.primaryContainer) {
                    Text(
                        text = stringResource(R.string.library_pinned_core),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            if (cog.revision > 0) {
                Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Text(
                        text = stringResource(R.string.library_revision_badge, cog.revision),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onTogglePin, enabled = !isSaving) {
                Icon(
                    imageVector = if (cog.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                    contentDescription = stringResource(if (cog.pinned) R.string.library_unpin_action else R.string.library_pin_action),
                    tint = if (cog.pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { copyToClipboard(memory.title, memory.content) }, enabled = !isSaving) {
                Icon(Icons.Outlined.ContentCopy, stringResource(R.string.library_copy_content))
            }
            Box {
                IconButton(onClick = { menu = true }, enabled = !isSaving) {
                    Icon(Icons.Outlined.MoreVert, stringResource(R.string.library_more))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.library_reinforce_action)) },
                        leadingIcon = { Icon(Icons.Outlined.Bolt, null) },
                        onClick = { menu = false; onReinforce() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.library_links_add)) },
                        leadingIcon = { Icon(Icons.Outlined.AddLink, null) },
                        onClick = { menu = false; onAddLink() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.library_move_to_folder)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Outlined.DriveFileMove, null) },
                        onClick = { menu = false; onMoveFolder() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.library_copy_uuid)) },
                        leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) },
                        onClick = { menu = false; copyToClipboard("UUID", memory.uuid) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(if (memory.archived) R.string.library_restore else R.string.library_archive)) },
                        leadingIcon = { Icon(if (memory.archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive, null) },
                        onClick = { menu = false; onArchive() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.memory_delete), color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { menu = false; confirmDelete = true },
                    )
                }
            }
            if (showCloseButton) {
                IconButton(onClick = onDismiss, enabled = !isSaving) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.memory_close))
                }
            }
        }

        // 滚动正文区
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SelectionContainer {
                Text(
                    text = memory.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            // 来源与位置一行
            Text(
                text = listOfNotNull(
                    memoryCategoryLabel(MemoryLibraryPolicy.category(memory)),
                    memoryOriginLabel(origin),
                    memory.folderPath?.takeIf { it.isNotBlank() } ?: stringResource(R.string.library_folder_root),
                    dateFormat.format(memory.updatedAt),
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

            if (memory.archived) {
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Archive, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = stringResource(R.string.library_archive_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            // 核心阅读正文
            SelectionContainer {
                Text(
                    text = memory.content,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            if (memory.tags.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    memory.tags.forEach { tag ->
                        Surface(
                            shape = KiyoriUiShapes.small,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        ) {
                            Text(
                                text = "#${tag.name}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            // 「允许 AI 使用」显式控制卡片（与归档正交，随时停用或启用 AI 调用）
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.card,
                colors = CardDefaults.cardColors(
                    containerColor = if (cog.aiEnabled) MaterialTheme.colorScheme.surfaceContainerLow
                    else MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.4f),
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = if (cog.aiEnabled) Icons.Outlined.AutoAwesome else Icons.Outlined.PauseCircleOutline,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = if (cog.aiEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.library_ai_use_title),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = stringResource(R.string.library_ai_use_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = cog.aiEnabled,
                        onCheckedChange = { onToggleAiEnabled() },
                        enabled = !isSaving,
                    )
                }
            }

            // 双时态与双向版本演进链（前序版本 ← 当前 → 替代新版）
            if (
                temporalStatus != MemoryCognitivePolicy.TEMPORAL_ACTIVE ||
                cog.validFromMs != null ||
                cog.validUntilMs != null ||
                supersedesMemory != null ||
                supersededByMemory != null
            ) {
                val windowText = buildString {
                    append(cog.validFromMs?.let(MemoryCognitivePolicy::formatDate) ?: "…")
                    append(" → ")
                    append(cog.validUntilMs?.let(MemoryCognitivePolicy::formatDate) ?: "∞")
                }
                val isAlert = temporalStatus == MemoryCognitivePolicy.TEMPORAL_EXPIRED ||
                    temporalStatus == MemoryCognitivePolicy.TEMPORAL_SUPERSEDED
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = if (isAlert) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Schedule,
                                null,
                                Modifier.size(16.dp),
                                tint = if (isAlert) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            )
                            val statusText = when (temporalStatus) {
                                MemoryCognitivePolicy.TEMPORAL_SUPERSEDED -> stringResource(R.string.library_temporal_superseded)
                                MemoryCognitivePolicy.TEMPORAL_EXPIRED -> stringResource(R.string.library_temporal_expired)
                                MemoryCognitivePolicy.TEMPORAL_UPCOMING -> stringResource(R.string.library_temporal_upcoming)
                                else -> stringResource(R.string.library_temporal_window, windowText)
                            }
                            Text(
                                text = if (temporalStatus == MemoryCognitivePolicy.TEMPORAL_ACTIVE) statusText else "$statusText · $windowText",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = if (isAlert) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        if (supersedesMemory != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(KiyoriUiShapes.small)
                                    .clickable { onOpenNeighbor(supersedesMemory) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Outlined.History, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = "${stringResource(R.string.library_version_previous)}：${supersedesMemory.title}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (supersededByMemory != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(KiyoriUiShapes.small)
                                    .clickable { onOpenNeighbor(supersededByMemory) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = "${stringResource(R.string.library_version_next)}：${supersededByMemory.title}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // 认知显著性指标条
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DetailMetricChip(
                    label = "${stringResource(R.string.library_activation_label)} ${(activation * 100.0).roundToInt()}%",
                    highlighted = activation >= 0.70,
                )
                DetailMetricChip("${stringResource(R.string.memory_importance)} ${(memory.importance * 100f).roundToInt()}%")
                DetailMetricChip("${stringResource(R.string.memory_credibility)} ${(memory.credibility * 100f).roundToInt()}%")
                DetailMetricChip(stringResource(R.string.library_recalls_count, cog.recallCount))
            }

            // 一跳关联知识网络
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Outlined.Hub, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = "${stringResource(R.string.library_links_section)} (${neighbors.size})",
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                TextButton(onClick = onAddLink, enabled = !isSaving) {
                    Icon(Icons.Outlined.AddLink, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.library_links_add))
                }
            }

            if (neighbors.isEmpty()) {
                Text(
                    text = stringResource(R.string.library_links_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    neighbors.forEach { link ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !isSaving) { onOpenNeighbor(link.peer) },
                            shape = KiyoriUiShapes.control,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = if (link.outgoing) Icons.AutoMirrored.Outlined.ArrowForward else Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = if (link.type == "contradicts") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = link.peer.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val detailLine = buildString {
                                        append(link.type)
                                        append(" · ")
                                        append("${(link.weight * 100f).roundToInt()}%")
                                        if (link.description.isNotBlank()) append(" · ${link.description}")
                                    }
                                    Text(
                                        text = detailLine,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteLink(link.linkId) },
                                    enabled = !isSaving,
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.Close,
                                        contentDescription = stringResource(R.string.memory_delete),
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 可折叠技术信息（UUID、向量状态、来源键）
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            TextButton(onClick = { showTechMeta = !showTechMeta }, contentPadding = PaddingValues(0.dp)) {
                Text(stringResource(R.string.library_details))
                Spacer(Modifier.width(4.dp))
                Icon(if (showTechMeta) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
            }
            if (showTechMeta) {
                val indexStatus = when {
                    !cloudConfig.enabled -> stringResource(R.string.library_index_local)
                    MemoryLibraryPolicy.compatible(
                        memory.embedding,
                        memory.embeddingModelKey,
                        memory.embeddingContentHash,
                        cloudConfig,
                        "${memory.title}\n${memory.content}",
                    ) -> stringResource(R.string.library_index_ready)
                    else -> stringResource(R.string.library_index_pending)
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DetailMetaRow(stringResource(R.string.memory_source), memorySourceLabel(memory.source))
                    DetailMetaRow(stringResource(R.string.memory_created_at), dateFormat.format(memory.createdAt))
                    DetailMetaRow(stringResource(R.string.library_updated_at), dateFormat.format(memory.updatedAt))
                    DetailMetaRow(stringResource(R.string.memory_embedding_dimension_usage), indexStatus)
                    DetailMetaRow("UUID", memory.uuid)
                }
            }
        }

        // 底部固定主操作栏
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(onClick = onReinforce, enabled = !isSaving) {
                Icon(Icons.Outlined.Bolt, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.library_reinforce_action))
            }
            Button(onClick = onEdit, enabled = !isSaving) {
                Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.memory_edit))
            }
        }
    }

    if (confirmDelete) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.memory_delete),
            message = stringResource(R.string.library_delete_confirm),
            onConfirm = {
                confirmDelete = false
                onDelete()
            },
            onDismiss = { confirmDelete = false },
            confirmText = stringResource(R.string.memory_delete),
            dismissText = stringResource(R.string.memory_cancel),
            destructive = true,
            busy = isSaving,
        )
    }
}

/** 宽屏双栏右侧未选中条目时的沉浸式空间概览工作台。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MemoryDetailEmptyWorkspacePane(
    spaceName: String,
    insights: MemorySpaceInsights,
    pendingProposalCount: Int,
    onOpenReview: () -> Unit,
    onCreateMemory: () -> Unit,
    onCreateDiary: () -> Unit,
    onImportDocument: () -> Unit,
    onOpenMemory: (Memory) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Outlined.Psychology,
                        null,
                        Modifier.size(22.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Column {
                    Text(
                        text = spaceName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.library_detail_placeholder_title),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = stringResource(R.string.library_detail_placeholder_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 快捷操作行
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(onClick = onCreateMemory) {
                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.library_new_memory))
            }
            OutlinedButton(onClick = onCreateDiary) {
                Icon(Icons.AutoMirrored.Outlined.EventNote, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.library_new_diary))
            }
            OutlinedButton(onClick = onImportDocument) {
                Icon(Icons.Outlined.UploadFile, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.library_import))
            }
        }

        if (pendingProposalCount > 0) {
            Card(
                onClick = onOpenReview,
                shape = KiyoriUiShapes.card,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Icons.Outlined.AutoAwesome, null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                    Text(
                        text = stringResource(R.string.library_review_banner_title, pendingProposalCount),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = stringResource(R.string.library_review_banner_action),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        if (insights.pinnedMemories.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.library_pinned_section),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                insights.pinnedMemories.take(4).forEach { pinned ->
                    Card(
                        onClick = { onOpenMemory(pinned) },
                        shape = KiyoriUiShapes.control,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Filled.PushPin, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = pinned.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = pinned.content.take(120),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailMetricChip(label: String, highlighted: Boolean = false) {
    Surface(
        shape = KiyoriUiShapes.small,
        color = if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun DetailMetaRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(12.dp))
        SelectionContainer {
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
