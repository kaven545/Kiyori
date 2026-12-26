package com.kiyori.feature.workflows.components

import com.kiyori.ui.components.KiyoriModalDialog
import com.kiyori.ui.components.kiyoriModalDialogSurface
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.ui.components.KiyoriDialogDismissButton

/**
 * 节点操作菜单对话框
 * 长按节点时显示，提供编辑和连接选项
 */
@Composable
fun NodeActionMenuDialog(
    nodeName: String,
    onEdit: () -> Unit,
    onViewLogs: () -> Unit,
    onConnect: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    KiyoriModalDialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .fillMaxWidth()
                .kiyoriModalDialogSurface(shape = KiyoriUiShapes.dialog),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = nodeName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                NodeActionMenuRow(
                    icon = Icons.Outlined.Edit,
                    label = stringResource(R.string.workflow_action_edit_node),
                    onClick = {
                        onDismiss()
                        onEdit()
                    }
                )

                NodeActionMenuRow(
                    icon = Icons.Outlined.Description,
                    label = stringResource(R.string.workflow_view_logs),
                    onClick = {
                        onDismiss()
                        onViewLogs()
                    }
                )

                NodeActionMenuRow(
                    icon = Icons.Default.Link,
                    label = stringResource(R.string.workflow_create_connection),
                    onClick = {
                        onDismiss()
                        onConnect()
                    }
                )

                NodeActionMenuRow(
                    icon = Icons.Outlined.Delete,
                    label = stringResource(R.string.workflow_action_delete_node),
                    contentColor = MaterialTheme.colorScheme.error,
                    onClick = {
                        onDismiss()
                        onDelete()
                    }
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    KiyoriDialogDismissButton(
                        text = stringResource(R.string.cancel_action),
                        onClick = onDismiss
                    )
                }
            }
        }
    }
}

@Composable
private fun NodeActionMenuRow(
    icon: ImageVector,
    label: String,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(KiyoriUiShapes.control)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

