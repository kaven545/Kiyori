package com.kiyori.feature.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.defaultTool.websession.extension.InstalledBrowserExtension
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.runtime.browser.presentation.BrowserPresentationCoordinator
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriStatusChip
import com.kiyori.ui.components.KiyoriSwitch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun BrowserExtensionCards(
    items: List<InstalledBrowserExtension>,
    coordinator: BrowserPresentationCoordinator,
) {
    val mist = kiyoriMistBackdropColors()
    val pluginColors = WebSessionBrowserMenuTone.PLUGINS.resolveColors()
    var selectedId by remember { mutableStateOf<String?>(null) }
    var selectedSourcePath by remember { mutableStateOf<String?>(null) }
    var sourceMenuExpanded by remember { mutableStateOf(false) }
    var deleteId by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val diagnostics by coordinator.browserExtensionDiagnostics.collectAsState()
    fun perform(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block() } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message ?: failure.javaClass.simpleName }
            finally { busy = false }
        }
    }
    items.forEach { item ->
        KiyoriGlassCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 14.dp,
            onClick = {
                selectedId = item.id
                selectedSourcePath = item.bundle.files.keys.sorted().firstOrNull()
            },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                WebSessionBrowserMenuIconBadge(
                    imageVector = Icons.Filled.Extension,
                    tone = WebSessionBrowserMenuTone.PLUGINS,
                    contentDescription = null,
                    containerSize = 38.dp,
                    iconSize = 20.dp,
                    shape = CircleShape,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = item.bundle.manifest.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        KiyoriStatusChip(
                            text = stringResource(R.string.browser_extension_custom_version, item.bundle.manifest.version),
                            tone = if (item.enabled) KiyoriSemanticTone.BLUE else null,
                        )
                    }
                    if (item.bundle.manifest.description.isNotBlank()) {
                        Text(
                            text = item.bundle.manifest.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                KiyoriSwitch(
                    checked = item.enabled,
                    enabled = !busy,
                    accentColor = pluginColors.icon,
                    onCheckedChange = { enabled ->
                        perform { coordinator.setBrowserExtensionEnabled(item.id, item.revision, enabled) }
                    },
                )
            }
        }
    }
    val selected = items.firstOrNull { it.id == selectedId }
    if (selected != null && deleteId == null && error == null) {
        val sourceEntry = selected.bundle.files[selectedSourcePath]?.let { selectedSourcePath.orEmpty() to it }
            ?: selected.bundle.files.toSortedMap().entries.firstOrNull()?.let { it.key to it.value }
        val matchRules = selected.bundle.manifest.content_scripts.flatMap { it.matches }.distinct()
        val recentDiagnostics = diagnostics
            .filter { it.extensionId == selected.id && it.revision == selected.revision }
            .takeLast(10)
        KiyoriAlertDialog(
            onDismissRequest = { selectedId = null; sourceMenuExpanded = false },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    WebSessionBrowserMenuIconBadge(
                        imageVector = Icons.Filled.Extension,
                        tone = WebSessionBrowserMenuTone.PLUGINS,
                        contentDescription = null,
                        containerSize = 34.dp,
                        iconSize = 18.dp,
                        shape = KiyoriUiShapes.control,
                    )
                    Text(
                        text = selected.bundle.manifest.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = KiyoriUiShapes.control,
                        color = mist.sunkenFill,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = selected.id,
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.browser_extension_reload_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (matchRules.isNotEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = KiyoriUiShapes.control,
                            color = mist.cardFill,
                            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp,
                        ) {
                            Text(
                                text = matchRules.joinToString("\n"),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                    if (recentDiagnostics.isNotEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = KiyoriUiShapes.control,
                            color = mist.sunkenFill,
                            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp,
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                recentDiagnostics.forEachIndexed { index, diagnostic ->
                                    Text(
                                        text = "${diagnostic.state} · ${diagnostic.sessionId}\n${diagnostic.detail}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (index != recentDiagnostics.lastIndex) {
                                        HorizontalDivider(
                                            thickness = KiyoriSurfaceTokens.outlineWidth,
                                            color = mist.rowDivider,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        selected.bundle.manifest.action?.let { action ->
                            OutlinedButton(
                                enabled = selected.enabled && !busy,
                                onClick = {
                                    perform { coordinator.invokeBrowserExtensionAction(selected.id) }
                                },
                                shape = KiyoriUiShapes.control,
                                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(action.default_title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        OutlinedButton(
                            enabled = !busy,
                            onClick = { deleteId = selected.id },
                            shape = KiyoriUiShapes.control,
                            border = BorderStroke(
                                KiyoriSurfaceTokens.outlineWidth,
                                MaterialTheme.colorScheme.error.copy(alpha = 0.40f),
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.browser_extension_delete), maxLines = 1)
                        }
                    }
                    sourceEntry?.let { (path, source) ->
                        Box(Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { sourceMenuExpanded = true },
                                shape = KiyoriUiShapes.control,
                                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = path,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = Icons.Filled.KeyboardArrowDown,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            DropdownMenu(
                                expanded = sourceMenuExpanded,
                                onDismissRequest = { sourceMenuExpanded = false },
                                shape = WebSessionBrowserPopupShape,
                                containerColor = mist.sheetFallbackFill,
                                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.sheetHairline),
                            ) {
                                selected.bundle.files.keys.sorted().forEach { sourcePath ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = sourcePath,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontFamily = FontFamily.Monospace,
                                            )
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                        onClick = {
                                            selectedSourcePath = sourcePath
                                            sourceMenuExpanded = false
                                        },
                                    )
                                }
                            }
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = KiyoriUiShapes.control,
                            color = mist.sunkenFill,
                            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp,
                        ) {
                            SelectionContainer {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = source.take(16000),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                    if (source.length > 16000) {
                                        Text(
                                            text = stringResource(R.string.browser_extension_source_truncated),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                KiyoriDialogConfirmButton(
                    text = stringResource(android.R.string.ok),
                    onClick = { selectedId = null; sourceMenuExpanded = false },
                )
            },
        )
    }
    val deleting = items.firstOrNull { it.id == deleteId }
    if (deleting != null && error == null) {
        KiyoriAlertDialog(
            onDismissRequest = { deleteId = null },
            title = { Text(stringResource(R.string.browser_extension_delete), fontWeight = FontWeight.SemiBold) },
            text = { Text(stringResource(R.string.browser_extension_delete_confirm, deleting.bundle.manifest.name)) },
            confirmButton = {
                KiyoriDialogConfirmButton(
                    text = stringResource(R.string.browser_extension_delete),
                    enabled = !busy,
                    destructive = true,
                    onClick = {
                        perform {
                            coordinator.deleteBrowserExtension(deleting.id, deleting.revision)
                            deleteId = null
                            selectedId = null
                        }
                    },
                )
            },
            dismissButton = {
                KiyoriDialogDismissButton(
                    text = stringResource(android.R.string.cancel),
                    onClick = { deleteId = null },
                )
            },
        )
    }
    error?.let { message ->
        KiyoriAlertDialog(
            onDismissRequest = { error = null },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { error = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )
    }
}
