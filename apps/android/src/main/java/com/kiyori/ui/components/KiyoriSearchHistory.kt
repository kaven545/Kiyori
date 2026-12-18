package com.kiyori.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors
import com.kiyori.design.theme.KiyoriSearchGeometry

@Composable
internal fun KiyoriSearchHistoryPrivacyAction(
    privateMode: Boolean,
    enabled: Boolean = true,
    onToggle: () -> Unit,
) {
    val name = when {
        !enabled -> R.string.web_session_incognito_unavailable
        privateMode -> R.string.web_session_incognito_mode
        else -> R.string.web_session_normal_mode
    }
    IconButton(onClick = onToggle, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(
            if (privateMode) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
            stringResource(name),
            Modifier.size(KiyoriSearchGeometry.icon.dp),
        )
    }
}

/** 同行放不下时把编辑动作整体移到下一行，标题和隐私开关保持相邻。 */
@Composable
internal fun KiyoriSearchHistoryHeader(
    hasHistory: Boolean,
    isEditing: Boolean,
    onEdit: () -> Unit,
    onClear: () -> Unit,
    onDone: () -> Unit,
    pendingCount: Int,
    leadingAction: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    saving: Boolean = false,
) {
    val showProgress = rememberDelayedLoading(saving)
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.web_session_search_history),
                modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (leadingAction != null) {
                Spacer(Modifier.width(4.dp))
                leadingAction()
            }
        }
        when {
            showProgress -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
            hasHistory && isEditing -> Row(verticalAlignment = Alignment.CenterVertically) {
                // 长翻译可在各自槽内换行，不能由先测量的“清空”挤掉“完成”。
                CompactHistoryAction(
                    stringResource(R.string.clear_action), MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f, fill = false), enabled = enabled && !saving, onClick = onClear,
                )
                VerticalDivider(Modifier.height(12.dp))
                CompactHistoryAction(
                    stringResource(R.string.done), MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f, fill = false), enabled = enabled && !saving, onClick = onDone,
                )
            }
            hasHistory -> IconButton(onClick = onEdit, enabled = enabled && !saving, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.web_session_edit_search_history))
            }
        }
    }
    if (isEditing && hasHistory && !saving) {
        val instruction = stringResource(R.string.web_session_search_history_edit_hint)
        val selection = stringResource(R.string.web_session_search_pending_delete, pendingCount.coerceAtLeast(1))
        val hintStyle = MaterialTheme.typography.bodySmall
        val measurer = rememberTextMeasurer()
        Text(
            text = if (pendingCount == 0) instruction else selection,
            style = hintStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            // 两种提示占用同一高度，首次选择后下一枚标签不会突然移到手指下方。
            modifier = Modifier.fillMaxWidth().layout { measurable, constraints ->
                val current = measurable.measure(constraints)
                val other = measurer.measure(
                    text = if (pendingCount == 0) selection else instruction,
                    style = hintStyle,
                    constraints = constraints,
                )
                layout(current.width, maxOf(current.height, other.size.height)) {
                    current.placeRelative(0, 0)
                }
            }.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/** 各宿主保留自己的历史存储和提交事务。 */
@Composable
internal fun KiyoriSearchHistorySection(
    queries: List<String>,
    hasHistory: Boolean,
    isEditing: Boolean,
    onEdit: () -> Unit,
    onClear: () -> Unit,
    onDone: () -> Unit,
    onOpen: (String) -> Unit,
    onDelete: (String) -> Unit,
    pendingCount: Int,
    leadingAction: (@Composable () -> Unit)? = null,
    saving: Boolean = false,
    saveFailed: Boolean = false,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        KiyoriSearchHistoryHeader(hasHistory, isEditing, onEdit, onClear, onDone, pendingCount,
            leadingAction = leadingAction, saving = saving)
        if (saveFailed) Text(
            stringResource(R.string.kiyori_settings_operation_failed),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
        if (!hasHistory) {
            Text(
                stringResource(R.string.web_session_no_search_history),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                queries.forEach { query ->
                    key(query) {
                        SearchHistoryTag(query, isEditing, { onOpen(query) }, { onDelete(query) }, enabled = !saving)
                    }
                }
            }
        }
    }
}

@Composable
internal fun CompactHistoryAction(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
        shape = KiyoriUiShapes.control,
        colors = ButtonDefaults.textButtonColors(contentColor = color),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center)
    }
}

@Composable
internal fun SearchHistoryClearConfirmationDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    KiyoriModalDialog(onDismissRequest = onDismiss, contentAlignment = Alignment.BottomCenter) {
        Surface(
            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
            shape = KiyoriUiShapes.dialog,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    stringResource(R.string.web_session_clear_search_history_confirmation),
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                FilledTonalButton(
                    onClick = onConfirm,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = KiyoriUiShapes.control,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                ) {
                    Text(stringResource(R.string.web_session_clear_search_history_confirm), textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = KiyoriUiShapes.control,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                ) {
                    Text(stringResource(R.string.cancel_action), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
internal fun SearchHistoryTag(
    text: String,
    isEditing: Boolean,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    enabled: Boolean = true,
) {
    val deleteColors = KiyoriSemanticTone.RED.resolveColors()
    Box(
        modifier =
            Modifier
                .widthIn(min = 48.dp, max = 250.dp)
                .heightIn(min = 48.dp)
                // 点击区归整个历史项持有，视觉胶囊仍保持紧凑；编辑时同一个目标执行删除。
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClickLabel = if (isEditing) stringResource(R.string.web_session_delete_search_history_item) else null,
                    onClick = if (isEditing) onDelete else onOpen,
                ),
        contentAlignment = Alignment.CenterStart,
    ) {
        // 胶囊顶部与右侧预留空间给右上角红色删除叉号，避免图标被父容器裁切或命中区失效。
        Box(
            modifier =
                Modifier
                    .padding(top = 8.dp, end = 8.dp, bottom = 8.dp)
                    .clip(KiyoriUiShapes.field),
            contentAlignment = Alignment.Center,
        ) {
            Surface(shape = KiyoriUiShapes.field, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Box(
                    Modifier
                        .heightIn(min = 32.dp)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (isEditing) {
            Surface(
                modifier = Modifier.align(Alignment.TopEnd).size(20.dp),
                shape = CircleShape,
                color = deleteColors.container,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.background),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = null,
                    tint = deleteColors.icon,
                    modifier = Modifier.padding(3.dp),
                )
            }
        }
    }
}
