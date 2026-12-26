package com.kiyori.feature.chat.components.config

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R

/**
 * Dialog that explains the token usage policy before redirecting to the token configuration screen.
 *
 * @param onDismiss Callback when the dialog is dismissed
 * @param onConfirm Callback when user confirms and wants to navigate to token page
 */
@Composable
fun TokenInfoDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    com.kiyori.ui.components.KiyoriConfirmDialog(
        title = stringResource(id = R.string.token_info_title),
        message = stringResource(id = R.string.token_info_content),
        confirmText = stringResource(id = R.string.token_info_confirm),
        dismissText = stringResource(id = R.string.token_info_cancel),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}
