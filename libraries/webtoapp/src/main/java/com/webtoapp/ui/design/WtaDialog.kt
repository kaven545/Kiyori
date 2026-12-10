package com.webtoapp.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.webtoapp.embedded.WebToAppDesign

/**
 * 嵌入 Kiyori 时直接委托宿主唯一 `KiyoriAlertDialog`（固定 28dp 圆角与浮层表面角色），
 * 让全部 50+ 业务弹窗一次性统一为 Kiyori 设计语言。
 */
@Composable
fun WtaAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: ImageVector? = null,
    iconTint: Color? = null,
    title: String? = null,
    text: String? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
) {
    val resolvedIconTint = iconTint ?: MaterialTheme.colorScheme.primary
    val iconSlot: (@Composable () -> Unit)? = icon?.let { iconVector ->
        {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(WtaRadius.IconPlate))
                    .background(resolvedIconTint.copy(alpha = WtaAlpha.MutedContainer)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = iconVector,
                    contentDescription = null,
                    tint = resolvedIconTint,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
    val titleSlot: (@Composable () -> Unit)? = title?.let { titleText ->
        {
            Text(
                text = titleText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
    val textSlot: (@Composable () -> Unit)? = when {
        content != null -> {
            {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(WtaSpacing.ContentGap),
                    content = content,
                )
            }
        }
        text != null -> {
            {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        else -> null
    }

    if (WebToAppDesign.isInstalled) {
        WebToAppDesign.AlertDialog(
            onDismissRequest = onDismissRequest,
            confirmButton = confirmButton,
            modifier = modifier.widthIn(max = 420.dp),
            dismissButton = dismissButton,
            icon = iconSlot,
            title = titleSlot,
            text = textSlot,
            properties = properties,
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier.widthIn(max = 420.dp),
        dismissButton = dismissButton,
        icon = iconSlot,
        title = titleSlot,
        text = textSlot,
        shape = RoundedCornerShape(WtaRadius.Dialog),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        iconContentColor = resolvedIconTint,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        tonalElevation = 0.dp,
        properties = properties,
    )
}
