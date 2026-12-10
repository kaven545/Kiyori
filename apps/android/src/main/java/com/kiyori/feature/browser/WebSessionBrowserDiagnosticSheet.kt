package com.kiyori.feature.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.browser.browser.BrowserDiagnosticCategory
import com.kiyori.runtime.browser.browser.BrowserDiagnosticEntry
import com.kiyori.runtime.browser.browser.BrowserDiagnosticLevel
import com.kiyori.runtime.browser.browser.BrowserDiagnosticRetention
import com.kiyori.runtime.browser.browser.BrowserDiagnosticScope
import com.kiyori.runtime.browser.browser.filterBrowserDiagnosticEntries
import com.kiyori.runtime.browser.browser.formatBrowserDiagnosticReport
import com.kiyori.ui.common.icons.KiyoriActionIcons
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
    val snackbarFeedback = rememberKiyoriSnackbarFeedback()
    val exportSuccessMessage = stringResource(R.string.export_success)
    val exportFailedMessage = stringResource(R.string.export_failed)
    val copiedToClipboardMessage = stringResource(R.string.copied_to_clipboard)
    var scope by rememberSaveable { mutableStateOf(BrowserDiagnosticScope.CURRENT_SESSION) }
    var level by rememberSaveable { mutableStateOf<BrowserDiagnosticLevel?>(null) }
    var category by rememberSaveable { mutableStateOf<BrowserDiagnosticCategory?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var newestFirst by rememberSaveable { mutableStateOf(true) }
    val filteredEntries =
        remember(entries, scope, activeSessionId, level, category, query, newestFirst) {
            val base = filterBrowserDiagnosticEntries(
                entries = entries,
                scope = scope,
                activeSessionId = activeSessionId,
                level = level,
                category = category,
                query = query,
            )
            if (newestFirst) base.asReversed() else base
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
    val errorCount = remember(scopeEntries) { scopeEntries.count { it.level == BrowserDiagnosticLevel.ERROR } }
    val warningCount = remember(scopeEntries) { scopeEntries.count { it.level == BrowserDiagnosticLevel.WARNING } }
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
                        snackbarFeedback.show(exportSuccessMessage)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        AppLogger.e(DIAGNOSTIC_SHEET_TAG, "Failed to export browser diagnostics", error)
                        snackbarFeedback.show(exportFailedMessage)
                    } finally {
                        reportOperationRunning = false
                    }
                }
            } else {
                reportOperationRunning = false
            }
        }

    Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
    Column(modifier = Modifier.fillMaxSize()) {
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
                                snackbarFeedback.show(copiedToClipboardMessage)
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                AppLogger.e(DIAGNOSTIC_SHEET_TAG, "Failed to copy browser diagnostics; use document export", error)
                                snackbarFeedback.show(exportFailedMessage)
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
                                snackbarFeedback.show(exportFailedMessage)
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

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DiagnosticSearchField(
                value = query,
                onValueChange = { query = it },
                onClear = { query = "" },
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = KiyoriUiShapes.control,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.heightIn(min = 48.dp).clickable { newestFirst = !newestFirst },
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Outlined.SwapVert, "切换排序", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if (newestFirst) "最新" else "顺序", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WebSessionFilterChip(
                stringResource(R.string.web_session_diagnostics_scope_current),
                scope == BrowserDiagnosticScope.CURRENT_SESSION,
                WebSessionBrowserMenuTone.DIAGNOSTICS,
                { scope = BrowserDiagnosticScope.CURRENT_SESSION },
            )
            WebSessionFilterChip(
                stringResource(R.string.web_session_diagnostics_scope_all),
                scope == BrowserDiagnosticScope.ALL_SESSIONS,
                WebSessionBrowserMenuTone.DIAGNOSTICS,
                { scope = BrowserDiagnosticScope.ALL_SESSIONS },
            )
            VerticalDivider(Modifier.height(16.dp))
            WebSessionFilterChip(
                "全部 (${scopeEntries.size})",
                level == null,
                WebSessionBrowserMenuTone.DIAGNOSTICS,
                { level = null },
            )
            WebSessionFilterChip(
                "错误 ($errorCount)",
                level == BrowserDiagnosticLevel.ERROR,
                WebSessionBrowserMenuTone.AD_MARKING,
                { level = if (level == BrowserDiagnosticLevel.ERROR) null else BrowserDiagnosticLevel.ERROR },
            )
            WebSessionFilterChip(
                "警告 ($warningCount)",
                level == BrowserDiagnosticLevel.WARNING,
                WebSessionBrowserMenuTone.DIAGNOSTICS,
                { level = if (level == BrowserDiagnosticLevel.WARNING) null else BrowserDiagnosticLevel.WARNING },
            )
            VerticalDivider(Modifier.height(16.dp))
            DiagnosticCategoryChip(
                label = "全部类别",
                selected = category == null,
            ) { category = null }
            BrowserDiagnosticCategory.entries.forEach { item ->
                DiagnosticCategoryChip(
                    label = item.name,
                    selected = category == item,
                    onClick = { category = if (category == item) null else item },
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

        if (filteredEntries.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow),
                contentAlignment = Alignment.Center,
            ) {
                KiyoriStateMessage(
                    title =
                        if (scopeEntries.isEmpty()) {
                            stringResource(R.string.web_session_diagnostics_empty)
                        } else {
                            stringResource(R.string.web_session_diagnostics_empty_filter)
                        },
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow),
                contentPadding = PaddingValues(start = 10.dp, top = 8.dp, end = 10.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(
                    items = filteredEntries,
                    key = { entry -> entry.sequence },
                ) { entry ->
                    DiagnosticRow(
                        entry = entry,
                        onCopyEntry = { text ->
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Kiyori diagnostic entry", text))
                            snackbarFeedback.show(copiedToClipboardMessage)
                        },
                    )
                }
            }
        }
    }
        SnackbarHost(
            hostState = snackbarFeedback.hostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 10.dp),
        )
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
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val selected = selectedIndex == index
            WebSessionFilterChip(label, selected, WebSessionBrowserMenuTone.DIAGNOSTICS, { onSelect(index) })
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
    WebSessionFilterChip(label, selected, WebSessionBrowserMenuTone.DIAGNOSTICS, onClick)
}

@Composable
private fun DiagnosticSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    WebSessionSearchField(value, onValueChange, onClear, stringResource(R.string.web_session_diagnostics_search_hint),
        WebSessionBrowserMenuTone.DIAGNOSTICS, modifier)
}

@Composable
private fun DiagnosticRow(
    entry: BrowserDiagnosticEntry,
    onCopyEntry: (String) -> Unit,
) {
    var expanded by remember(entry.sequence) { mutableStateOf(false) }
    val reducedMotion = rememberKiyoriReducedMotion()
    val locale = LocalConfiguration.current.locales[0]
    val levelColors =
        when (entry.level) {
            BrowserDiagnosticLevel.INFO -> KiyoriSemanticTone.BLUE
            BrowserDiagnosticLevel.WARNING -> KiyoriSemanticTone.ORANGE
            BrowserDiagnosticLevel.ERROR -> KiyoriSemanticTone.RED
        }.resolveColors()
    val hasExpandableContent = entry.details.isNotEmpty() || entry.message.length > 90
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surface,
        border = if (entry.level == BrowserDiagnosticLevel.ERROR) BorderStroke(0.5.dp, levelColors.icon.copy(alpha = 0.35f)) else null,
    ) {
        Row(modifier = Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxSize()
                    .background(levelColors.icon),
            )
            SelectionContainer(modifier = Modifier.weight(1f)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion))
                        .clickable { expanded = !expanded }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = entry.level.name,
                            color = levelColors.content,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .background(levelColors.container, KiyoriUiShapes.extraSmall)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                        Text(
                            text = entry.category.name,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                        Text(
                            text = entry.event,
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(start = 6.dp),
                        )
                        if (entry.repeatCount > 1) {
                            Text(
                                text = "×${entry.repeatCount}",
                                color = levelColors.icon,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(end = 5.dp),
                            )
                        }
                        Text(
                            text = DateFormat.getTimeInstance(DateFormat.SHORT, locale).format(Date(entry.timestamp)),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                        )
                        IconButton(
                            onClick = {
                                onCopyEntry(
                                    buildString {
                                        append("[${entry.level.name}] ${entry.category.name} · ${entry.event}")
                                        if (entry.message.isNotBlank()) append("\n${entry.message}")
                                        if (entry.host.isNotBlank()) append("\nhost: ${entry.host}")
                                        entry.details.forEach { (k, v) -> append("\n$k: $v") }
                                    },
                                )
                            },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.Outlined.ContentCopy, "复制条目", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (hasExpandableContent) {
                            Icon(
                                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (entry.message.isNotBlank()) {
                        Text(
                            text = entry.message,
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = if (expanded) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    if (expanded || entry.host.isNotBlank()) {
                        Row(
                            modifier = Modifier.padding(top = 4.dp).fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            entry.host.takeIf(String::isNotBlank)?.let { host ->
                                DiagnosticMetadata(label = host)
                            }
                            if (expanded) {
                                entry.profile?.let { profile ->
                                    DiagnosticMetadata(label = "${stringResource(R.string.web_session_diagnostics_detail_profile)}: ${profile.wireName}")
                                }
                                entry.sessionId?.let { sessionId ->
                                    DiagnosticMetadata(label = "${stringResource(R.string.web_session_diagnostics_detail_session)}: ${sessionId.take(8)}")
                                }
                                entry.documentToken?.let { documentToken ->
                                    DiagnosticMetadata(label = "${stringResource(R.string.web_session_diagnostics_detail_document)}: ${documentToken.take(8)}")
                                }
                            }
                        }
                    }
                    if (expanded && entry.details.isNotEmpty()) {
                        HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        entry.details.forEach { (key, value) ->
                            Text(
                                text = "$key: $value",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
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
