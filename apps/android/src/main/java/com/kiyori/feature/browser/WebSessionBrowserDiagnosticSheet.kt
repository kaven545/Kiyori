package com.kiyori.feature.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.browser.browser.BrowserDiagnosticCategory
import com.kiyori.runtime.browser.browser.BrowserDiagnosticEntry
import com.kiyori.runtime.browser.browser.BrowserDiagnosticRetention
import com.kiyori.runtime.browser.browser.BrowserDiagnosticLevel
import com.kiyori.runtime.browser.browser.BrowserDiagnosticScope
import com.kiyori.runtime.browser.browser.filterBrowserDiagnosticEntries
import com.kiyori.runtime.browser.browser.formatBrowserDiagnosticReport
import com.kiyori.ui.common.icons.KiyoriActionIcons
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun WebSessionBrowserDiagnosticSheet(
    entries: List<BrowserDiagnosticEntry>,
    retention: BrowserDiagnosticRetention,
    activeSessionId: String?,
    onClear: (BrowserDiagnosticScope) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val exportSuccessMessage = stringResource(R.string.export_success)
    val exportFailedMessage = stringResource(R.string.export_failed)
    val copiedToClipboardMessage = stringResource(R.string.copied_to_clipboard)
    var scope by rememberSaveable { mutableStateOf(BrowserDiagnosticScope.CURRENT_SESSION) }
    var level by rememberSaveable { mutableStateOf<BrowserDiagnosticLevel?>(null) }
    var category by rememberSaveable { mutableStateOf<BrowserDiagnosticCategory?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val filteredEntries =
        remember(entries, scope, activeSessionId, level, category, query) {
            filterBrowserDiagnosticEntries(
                entries = entries,
                scope = scope,
                activeSessionId = activeSessionId,
                level = level,
                category = category,
                query = query,
            )
        }
    val scopeEntries =
        remember(entries, scope, activeSessionId) {
            filterBrowserDiagnosticEntries(
                entries = entries,
                scope = scope,
                activeSessionId = activeSessionId,
                level = null,
                category = null,
                query = "",
            )
        }
    // 复制所选会话范围的完整时间线；视觉过滤不能让用户漏发 provider/UA/导航背景。
    val reportEntries = remember(scopeEntries, entries) {
        val contextEntries = entries.filter { it.category == BrowserDiagnosticCategory.PROVIDER || it.category == BrowserDiagnosticCategory.CAPABILITY }
        (scopeEntries + contextEntries).distinctBy { it.sequence }
    }
    val reportSelection = "scope=${scope.name} activeSession=$activeSessionId includesProviderContext=true"
    val buildReport = {
        formatBrowserDiagnosticReport(reportEntries, retention,
            reportSelection)
    }
    var pendingExportReport by remember { mutableStateOf<String?>(null) }
    var reportOperationRunning by remember { mutableStateOf(false) }
    val exportLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            val exportReport = pendingExportReport
            pendingExportReport = null
            if (uri != null && exportReport != null) {
                coroutineScope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            context.contentResolver.openOutputStream(uri, "wt").use { output ->
                                requireNotNull(output) { "Unable to open the selected diagnostic export document" }
                                output.writer(Charsets.UTF_8).use { writer -> writer.write(exportReport) }
                            }
                        }
                        Toast.makeText(context, exportSuccessMessage, Toast.LENGTH_SHORT).show()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        AppLogger.e(DIAGNOSTIC_SHEET_TAG, "Failed to export browser diagnostics", error)
                        Toast.makeText(context, exportFailedMessage, Toast.LENGTH_SHORT).show()
                    } finally {
                        reportOperationRunning = false
                    }
                }
            } else {
                reportOperationRunning = false
            }
        }

    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        WebSessionDrawerHeader(
            title = stringResource(R.string.web_session_diagnostics),
            leadingIcon = KiyoriActionIcons.diagnostics,
            tone = WebSessionBrowserMenuTone.DIAGNOSTICS,
            keepActionsWithTitle = true,
            actions = {
                IconButton(
                    enabled = scopeEntries.isNotEmpty() && !reportOperationRunning,
                    modifier = Modifier.size(48.dp),
                    onClick = {
                        if (reportOperationRunning) return@IconButton
                        reportOperationRunning = true
                        val snapshotReport = buildReport
                        coroutineScope.launch {
                            try {
                                val report = withContext(Dispatchers.Default) { snapshotReport() }
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Kiyori browser diagnostics", report))
                                Toast.makeText(context, copiedToClipboardMessage, Toast.LENGTH_SHORT).show()
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                AppLogger.e(DIAGNOSTIC_SHEET_TAG, "Failed to copy browser diagnostics; use document export", error)
                                Toast.makeText(context, exportFailedMessage, Toast.LENGTH_SHORT).show()
                            } finally {
                                reportOperationRunning = false
                            }
                        }
                    },
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(R.string.copy),
                    )
                }
                IconButton(
                    enabled = scopeEntries.isNotEmpty() && !reportOperationRunning,
                    modifier = Modifier.size(48.dp),
                    onClick = {
                        if (reportOperationRunning) return@IconButton
                        reportOperationRunning = true
                        val snapshotReport = buildReport
                        coroutineScope.launch {
                            try {
                                pendingExportReport = withContext(Dispatchers.Default) { snapshotReport() }
                                exportLauncher.launch(browserDiagnosticExportFileName())
                                // 从准备快照到选择文件、写入或取消结束前，禁止另一次报告操作覆盖快照。
                            } catch (error: CancellationException) {
                                pendingExportReport = null
                                reportOperationRunning = false
                                throw error
                            } catch (error: Exception) {
                                pendingExportReport = null
                                reportOperationRunning = false
                                AppLogger.e(DIAGNOSTIC_SHEET_TAG, "Failed to prepare browser diagnostic export", error)
                                Toast.makeText(context, exportFailedMessage, Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FileDownload,
                        contentDescription = stringResource(R.string.export),
                    )
                }
                IconButton(
                    enabled = scopeEntries.isNotEmpty(),
                    modifier = Modifier.size(48.dp),
                    onClick = { onClear(scope) },
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteSweep,
                        contentDescription = stringResource(R.string.web_session_diagnostics_clear),
                    )
                }
            },
        )

        DiagnosticSelectorRow(
            labels =
                listOf(
                    stringResource(R.string.web_session_diagnostics_scope_current),
                    stringResource(R.string.web_session_diagnostics_scope_all),
                ),
            selectedIndex = scope.ordinal,
            onSelect = { index -> scope = BrowserDiagnosticScope.entries[index] },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
        DiagnosticSelectorRow(
            labels =
                listOf(
                    stringResource(R.string.web_session_diagnostics_filter_all),
                    stringResource(R.string.web_session_diagnostics_filter_warning),
                    stringResource(R.string.web_session_diagnostics_filter_error),
                ),
            selectedIndex =
                when (level) {
                    null -> 0
                    BrowserDiagnosticLevel.WARNING -> 1
                    BrowserDiagnosticLevel.ERROR -> 2
                    BrowserDiagnosticLevel.INFO -> 0
                },
            onSelect = { index ->
                level =
                    when (index) {
                        1 -> BrowserDiagnosticLevel.WARNING
                        2 -> BrowserDiagnosticLevel.ERROR
                        else -> null
                    }
            },
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        DiagnosticCategoryRow(
            selected = category,
            onSelect = { category = it },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
        DiagnosticSearchField(
            value = query,
            onValueChange = { query = it },
            onClear = { query = "" },
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        Text(
            text = stringResource(R.string.web_session_diagnostics_capture_summary,
                scopeEntries.size, retention.evictedEntries),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (filteredEntries.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text =
                        if (scopeEntries.isEmpty()) {
                            stringResource(R.string.web_session_diagnostics_empty)
                        } else {
                            stringResource(R.string.web_session_diagnostics_empty_filter)
                        },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow),
                contentPadding = PaddingValues(start = 10.dp, top = 8.dp, end = 10.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                items(
                    items = filteredEntries,
                    key = { entry -> entry.sequence },
                ) { entry ->
                    DiagnosticRow(entry)
                }
            }
        }
    }
}

@Composable
private fun DiagnosticSelectorRow(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val selected = selectedIndex == index
            Surface(
                modifier = Modifier.weight(1f).height(34.dp).clickable { onSelect(index) },
                shape = KiyoriUiShapes.control,
                color =
                    if (selected) {
                        WebSessionBrowserMenuTone.DIAGNOSTICS.resolveColors().container
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = label,
                        color =
                            if (selected) {
                                WebSessionBrowserMenuTone.DIAGNOSTICS.resolveColors().content
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun DiagnosticCategoryRow(
    selected: BrowserDiagnosticCategory?,
    onSelect: (BrowserDiagnosticCategory?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        DiagnosticCategoryChip(
            label = stringResource(R.string.web_session_diagnostics_filter_all),
            selected = selected == null,
        ) { onSelect(null) }
        BrowserDiagnosticCategory.entries.forEach { category ->
            DiagnosticCategoryChip(
                label = category.name,
                selected = selected == category,
                onClick = { onSelect(category) },
            )
        }
    }
}

@Composable
private fun DiagnosticCategoryChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.height(30.dp).clickable(onClick = onClick),
        shape = KiyoriUiShapes.control,
        color =
            if (selected) {
                WebSessionBrowserMenuTone.DIAGNOSTICS.resolveColors().container
            } else {
                MaterialTheme.colorScheme.surface
            },
    ) {
        Box(modifier = Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                color =
                    if (selected) {
                        WebSessionBrowserMenuTone.DIAGNOSTICS.resolveColors().content
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun DiagnosticSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    KiyoriBrowserTheme {
        Surface(modifier = modifier.fillMaxWidth().heightIn(min = KiyoriSearchGeometry.fieldHeight.dp),
            shape = KiyoriUiShapes.field,
            color = MaterialTheme.colorScheme.background,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = KiyoriSearchGeometry.fieldHeight.dp).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp),
                )
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    singleLine = true,
                    textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(WebSessionBrowserMenuTone.DIAGNOSTICS.resolveColors().icon),
                    decorationBox = { innerTextField ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (value.isBlank()) {
                                Text(
                                    text = stringResource(R.string.web_session_diagnostics_search_hint),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
                if (value.isNotBlank()) {
                    IconButton(onClick = onClear, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.clear),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticRow(entry: BrowserDiagnosticEntry) {
    var expanded by remember(entry.sequence) { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    val levelColors =
        when (entry.level) {
            BrowserDiagnosticLevel.INFO -> KiyoriSemanticTone.BLUE
            BrowserDiagnosticLevel.WARNING -> KiyoriSemanticTone.ORANGE
            BrowserDiagnosticLevel.ERROR -> KiyoriSemanticTone.RED
        }.resolveColors()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        SelectionContainer {
        Column(modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 11.dp, vertical = 9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = entry.level.name,
                    color = levelColors.content,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .background(levelColors.container, RoundedCornerShape(5.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
                Text(
                    text = entry.category.name,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 7.dp),
                )
                Text(
                    text = entry.event,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 7.dp),
                )
                Text(
                    text = DateFormat.getTimeInstance(DateFormat.SHORT, locale).format(Date(entry.timestamp)),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                )
                if (entry.repeatCount > 1) {
                    Text(
                        text = "x${entry.repeatCount}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 5.dp),
                    )
                }
            }
            if (entry.message.isNotBlank()) {
                Text(
                    text = entry.message,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = if (expanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 5.dp),
                )
            }
            Row(
                modifier =
                    Modifier
                        .padding(top = 5.dp)
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                entry.host.takeIf(String::isNotBlank)?.let { host ->
                    DiagnosticMetadata(
                        label = "${stringResource(R.string.web_session_diagnostics_detail_host)}: $host",
                    )
                }
                entry.profile?.let { profile ->
                    DiagnosticMetadata(
                        label = "${stringResource(R.string.web_session_diagnostics_detail_profile)}: ${profile.wireName}",
                    )
                }
                entry.sessionId?.let { sessionId ->
                    DiagnosticMetadata(
                        label = "${stringResource(R.string.web_session_diagnostics_detail_session)}: ${sessionId.take(8)}",
                    )
                }
                entry.documentToken?.let { documentToken ->
                    DiagnosticMetadata(
                        label = "${stringResource(R.string.web_session_diagnostics_detail_document)}: ${documentToken.take(8)}",
                    )
                }
            }
            entry.details.forEach { (key, value) ->
                Text(
                    text = "$key: $value",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        }
    }
}

@Composable
private fun DiagnosticMetadata(label: String) {
    Text(
        text = label,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

private fun browserDiagnosticExportFileName(now: Date = Date()): String =
    "kiyori-browser-diagnostics-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(now)}.txt"

private const val DIAGNOSTIC_SHEET_TAG = "BrowserDiagnosticSheet"
