package com.kiyori.feature.chat.components.engine

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.capability.engines.PendingRequestRef
import com.kiyori.capability.engines.UserDecision
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriModalBottomDrawer

/**
 * Single-use approval sheet strictly bound to `(hostEpoch, threadId, turnId, rpcId, requestDigest)`.
 * Never allows persistent/blanket approvals in v1 and automatically hides when the request resolves
 * or the host epoch invalidates.
 */
@Composable
fun EngineApprovalSheet(
    request: PendingRequestRef?,
    onDismiss: () -> Unit,
    onDecide: (PendingRequestRef, UserDecision) -> Unit,
) {
    if (request == null) return

    KiyoriModalBottomDrawer(
        visible = true,
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.kiyori_engines_approval_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Surface(
                shape = KiyoriUiShapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = request.requestKind,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = request.summary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (request.affectedPaths.isNotEmpty()) {
                        Text(
                            text = request.affectedPaths.joinToString("\n"),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "Epoch #${request.hostEpoch} · RPC ${request.rpcId}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { onDecide(request, UserDecision.DECLINE) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.kiyori_engines_approval_decline))
                }
                if (UserDecision.ACCEPT.wireValue in request.availableDecisions) {
                    Button(
                        onClick = { onDecide(request, UserDecision.ACCEPT) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.kiyori_engines_approval_approve))
                    }
                }
            }
        }
    }
}
