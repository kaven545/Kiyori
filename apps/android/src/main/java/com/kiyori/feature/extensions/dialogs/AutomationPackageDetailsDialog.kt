package com.kiyori.feature.extensions.dialogs

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutomationPackageDetailsDialog(
    onDismiss: () -> Unit,
    message: String? = null
) {
    val displayMessage = message ?: stringResource(R.string.pkg_automation_removed)
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pkg_tip)) },
        text = {
            Text(
                text = displayMessage,
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            KiyoriDialogConfirmButton(
                text = stringResource(id = android.R.string.ok),
                onClick = onDismiss,
            )
        }
    )
}