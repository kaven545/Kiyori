package com.kiyori.ui.common.composedsl

import android.content.ClipData
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.logging.KiyoriDiagnosticRedactor
import com.kiyori.ui.components.toolboxOutputChunks
import kotlinx.coroutines.launch

/** 诊断正文独立滚动，操作始终可达；默认只展示说明，避免长堆栈挤掉小屏的重试按钮。 */
@Composable
internal fun ComposeDslFailurePanel(error: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    var details by rememberSaveable(error) { mutableStateOf(false) }
    var copied by rememberSaveable(error) { mutableStateOf(false) }
    val diagnostic = remember(error) { KiyoriDiagnosticRedactor.redact(error) }
    val chunks = remember(diagnostic) { toolboxOutputChunks(diagnostic) }
    val clipboard = LocalClipboard.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val copyLabel = stringResource(R.string.compose_dsl_copy_diagnostic)
    val copiedLabel = remember(resources, copyLabel) {
        runCatching { resources.getText(R.string.kiyori_dialog_copied).toString() }.getOrElse { copyLabel }
    }
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = KiyoriUiShapes.small,
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.compose_dsl_failure_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(if (error.contains("Cannot resolve module")) R.string.compose_dsl_missing_module
                    else R.string.compose_dsl_failure_hint), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (details) items(chunks) { chunk ->
                SelectionContainer {
                    Text(chunk, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = onRetry, shape = KiyoriUiShapes.control) { Text(stringResource(R.string.toolbox_retry)) }
            TextButton(onClick = { details = !details }) {
                Text(stringResource(if (details) R.string.compose_dsl_hide_diagnostic else R.string.compose_dsl_show_diagnostic))
            }
            TextButton(
                onClick = {
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(copyLabel, diagnostic)))
                        copied = true
                    }
                }
            ) {
                if (copied) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(if (copied) copiedLabel else copyLabel)
            }
        }
    }
}
