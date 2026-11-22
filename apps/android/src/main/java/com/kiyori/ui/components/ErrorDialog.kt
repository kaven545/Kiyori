package com.kiyori.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R

/**
 * 错误弹窗：完整显示错误消息（含堆栈），不做简化或截取，保持等宽排版与原始格式。
 * 外形、复制与滚动统一由 [KiyoriDetailDialog] 持有。
 */
@Composable
fun ErrorDialog(
    errorMessage: String,
    onDismiss: () -> Unit,
    properties: DialogProperties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = true),
) {
    KiyoriDetailDialog(
        title = stringResource(R.string.request_failed),
        detail = errorMessage.ifBlank { stringResource(R.string.unknown_error) },
        onDismiss = onDismiss,
        monospace = true,
        copyLabel = "Kiyori error",
        properties = properties,
    )
}
