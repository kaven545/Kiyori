package com.kiyori.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors
import com.kiyori.design.theme.KiyoriSearchGeometry

@Composable internal fun KiyoriSearchHistoryPrivacyAction(privateMode: Boolean,onToggle: () -> Unit) {
    Box(Modifier.size(48.dp).clip(KiyoriUiShapes.control).clickable(role = Role.Button,onClick = onToggle),contentAlignment = Alignment.Center) {
        Icon(if(privateMode) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
            stringResource(if(privateMode) R.string.web_session_incognito_mode else R.string.web_session_normal_mode),Modifier.size(KiyoriSearchGeometry.icon.dp))
    }
}

/** 浏览器全屏搜索和番剧直接复用此整块历史呈现；编辑事务与存储仍由领域宿主持有。 */
@Composable internal fun KiyoriSearchHistorySection(
    queries: List<String>,hasHistory: Boolean,isEditing: Boolean,onEdit: () -> Unit,onClear: () -> Unit,
    onDone: () -> Unit,onOpen: (String) -> Unit,onDelete: (String) -> Unit,
    leadingAction: (@Composable () -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth(),verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 34.dp),verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.web_session_search_history),style = MaterialTheme.typography.titleMedium,fontWeight = FontWeight.SemiBold)
            if(leadingAction != null) { Spacer(Modifier.width(4.dp)); leadingAction() }
            Spacer(Modifier.weight(1f))
            if(hasHistory) {
                if(isEditing) {
                    CompactHistoryAction(stringResource(R.string.clear_action),MaterialTheme.colorScheme.onSurfaceVariant,onClear)
                    Box(Modifier.width(1.dp).height(12.dp).background(MaterialTheme.colorScheme.outlineVariant))
                    CompactHistoryAction(stringResource(R.string.done),KiyoriSemanticTone.BLUE.resolveColors().icon,onDone)
                } else IconButton(onEdit,Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.DeleteOutline,stringResource(R.string.web_session_edit_search_history),Modifier.size(24.dp),tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if(!hasHistory) Text(stringResource(R.string.web_session_no_search_history),style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,modifier = Modifier.padding(vertical = 2.dp))
        else FlowRow(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(2.dp),verticalArrangement = Arrangement.spacedBy(0.dp)) {
            queries.forEach { query -> SearchHistoryTag(query,isEditing,{ onOpen(query) },{ onDelete(query) }) }
        }
    }
}

// 原浏览器全屏搜索的共同呈现；各领域继续持有自己的历史和编辑事务。
@Composable
internal fun CompactHistoryAction(
    text: String,
    color: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .clip(KiyoriUiShapes.control)
                .clickable(role = Role.Button, onClick = onClick)
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .padding(horizontal = 6.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = color, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun SearchHistoryClearConfirmationDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val destructiveColors = KiyoriSemanticTone.RED.resolveColors()

    KiyoriModalDialog(
        onDismissRequest = onDismiss,
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp),
            shape = KiyoriUiShapes.card,
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shadowElevation = 8.dp,
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text =
                        stringResource(
                            R.string.web_session_clear_search_history_confirmation,
                        ),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(16.dp))
                Surface(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .clickable(role = Role.Button, onClick = onConfirm),
                    shape = KiyoriUiShapes.control,
                    color = destructiveColors.container,
                    border = BorderStroke(1.5.dp, destructiveColors.icon),
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text =
                                stringResource(
                                    R.string.web_session_clear_search_history_confirm,
                                ),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = destructiveColors.content,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .clip(KiyoriUiShapes.control)
                            .clickable(role = Role.Button, onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.cancel_action),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = destructiveColors.content,
                    )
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
    reserveDeleteSpace: Boolean = false,
) {
    val deleteColors = KiyoriSemanticTone.RED.resolveColors()
    Box(
        modifier =
            Modifier
                .widthIn(min = 48.dp, max = 250.dp)
                .heightIn(min = 44.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        // 胶囊顶部与右侧预留空间给右上角红色删除叉号，避免图标被父容器裁切或命中区失效。
        Box(
            modifier =
                Modifier
                    .padding(top = 8.dp, end = 8.dp, bottom = 4.dp)
                    .clip(KiyoriUiShapes.field)
                    .then(
                        if (!isEditing) {
                            Modifier.clickable(
                                role = Role.Button,
                                onClick = onOpen,
                            )
                        } else {
                            Modifier
                        },
                    ),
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
            Box(
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onDelete),
                contentAlignment = Alignment.TopEnd,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.web_session_delete_search_history_item),
                    tint = deleteColors.icon,
                    modifier = Modifier.padding(top = 1.dp, end = 1.dp).size(15.dp),
                )
            }
        }
    }
}
