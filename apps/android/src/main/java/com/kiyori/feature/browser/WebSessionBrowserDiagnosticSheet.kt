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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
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
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriSheetIconButton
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
    val mist = kiyoriMistBackdropColors()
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
        formatBrowserDiagnosticReport(reportEntries, retention, reportSelection)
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

    val errorColors = KiyoriSemanticTone.RED.resolveColors()
    val warningColors = KiyoriSemanticTone.ORANGE.resolveColors()
    val headerCountText =
        if (scopeEntries.isEmpty()) null
        else if (filteredEntries.size == scopeEntries.size) "${scopeEntries.size} 条"
        else "${filteredEntries.size}/${scopeEntries.size}"

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            WebSessionDrawerHeader(
                title = stringResource(R.string.web_session_diagnostics),
                leadingIcon = KiyoriActionIcons.diagnostics,
                tone = WebSessionBrowserMenuTone.DIAGNOSTICS,
                countText = headerCountText,
                keepActionsWithTitle = true,
                actions = {
                    KiyoriSheetIconButton(
                        icon = Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(R.string.copy),
                        enabled = scopeEntries.isNotEmpty() && !reportOperationRunning,
                        modifier = Modifier.size(48.dp),
                        onClick = {
                            if (reportOperationRunning) return@KiyoriSheetIconButton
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
                    )
                    KiyoriSheetIconButton(
                        icon = Icons.Outlined.FileDownload,
                        contentDescription = stringResource(R.string.export),
                        enabled = scopeEntries.isNotEmpty() && !reportOperationRunning,
                        modifier = Modifier.size(48.dp),
                        onClick = {
                            if (reportOperationRunning) return@KiyoriSheetIconButton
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
                    )
                    KiyoriSheetIconButton(
                        icon = Icons.Outlined.DeleteSweep,
                        contentDescription = stringResource(R.string.web_session_diagnostics_clear),
                        enabled = scopeEntries.isNotEmpty(),
                        tint = errorColors.icon,
                        modifier = Modifier.size(48.dp),
                        onClick = { onClear(scope) },
                    )
                },
            )

            // 紧凑保留摘要条：直接呈现环形缓冲保留量、字符占用与错误/警告计数。
            KiyoriGlassCard(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                cornerRadius = 12.dp,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "保留 ${retention.retainedEntries} 条 · ${formatDiagnosticCharCount(retention.retainedCharacters)}",
                        style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (retention.evictedEntries > 0L) {
                        Text(
                            text = "已滚动淘汰 ${retention.evictedEntries}",
                            style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (errorCount > 0) {
                        Text(
                            text = "错误 $errorCount",
                            style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                            fontWeight = FontWeight.SemiBold,
                            color = errorColors.content,
                            modifier = Modifier
                                .background(errorColors.container, KiyoriUiShapes.pill)
                                .padding(horizontal = 7.dp, vertical = 1.dp),
                        )
                    }
                    if (warningCount > 0) {
                        Text(
                            text = "警告 $warningCount",
                            style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                            fontWeight = FontWeight.SemiBold,
                            color = warningColors.content,
                            modifier = Modifier
                                .background(warningColors.container, KiyoriUiShapes.pill)
                                .padding(horizontal = 7.dp, vertical = 1.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DiagnosticSearchField(
                    value = query,
                    onValueChange = { query = it },
                    onClear = { query = "" },
                    modifier = Modifier.weight(1f),
                )
                val sortInteraction = remember { MutableInteractionSource() }
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = mist.pillFill,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .kiyoriPressScale(sortInteraction)
                        .clip(KiyoriUiShapes.control)
                        .clickable(
                            interactionSource = sortInteraction,
                            indication = ripple(),
                            role = Role.Button,
                            onClick = { newestFirst = !newestFirst },
                        ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SwapVert,
                            contentDescription = "切换排序",
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = if (newestFirst) "最新" else "顺序",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KiyoriCapsuleChip(
                    label = stringResource(R.string.web_session_diagnostics_scope_current),
                    selected = scope == BrowserDiagnosticScope.CURRENT_SESSION,
                    onClick = { scope = BrowserDiagnosticScope.CURRENT_SESSION },
                    compact = true,
                )
                KiyoriCapsuleChip(
                    label = stringResource(R.string.web_session_diagnostics_scope_all),
                    selected = scope == BrowserDiagnosticScope.ALL_SESSIONS,
                    onClick = { scope = BrowserDiagnosticScope.ALL_SESSIONS },
                    compact = true,
                )
                VerticalDivider(modifier = Modifier.height(16.dp), color = mist.chromeHairline)
                KiyoriCapsuleChip(
                    label = "全部 (${scopeEntries.size})",
                    selected = level == null,
                    onClick = { level = null },
                    compact = true,
                )
                KiyoriCapsuleChip(
                    label = "错误 ($errorCount)",
                    selected = level == BrowserDiagnosticLevel.ERROR,
                    onClick = { level = if (level == BrowserDiagnosticLevel.ERROR) null else BrowserDiagnosticLevel.ERROR },
                    compact = true,
                )
                KiyoriCapsuleChip(
                    label = "警告 ($warningCount)",
                    selected = level == BrowserDiagnosticLevel.WARNING,
                    onClick = { level = if (level == BrowserDiagnosticLevel.WARNING) null else BrowserDiagnosticLevel.WARNING },
                    compact = true,
                )
                VerticalDivider(modifier = Modifier.height(16.dp), color = mist.chromeHairline)
                DiagnosticCategoryChip(
                    label = "全部类别",
                    selected = category == null,
                    onClick = { category = null },
                )
                BrowserDiagnosticCategory.entries.forEach { item ->
                    DiagnosticCategoryChip(
                        label = item.name,
                        selected = category == item,
                        onClick = { category = if (category == item) null else item },
                    )
                }
            }

            HorizontalDivider(
                thickness = KiyoriSurfaceTokens.outlineWidth,
                color = mist.chromeHairline,
            )

            if (filteredEntries.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    WebSessionEmptyState(
                        icon = if (scopeEntries.isEmpty()) Icons.Outlined.Description else Icons.Outlined.Search,
                        title =
                            if (scopeEntries.isEmpty()) {
                                stringResource(R.string.web_session_diagnostics_empty)
                            } else {
                                stringResource(R.string.web_session_diagnostics_empty_filter)
                            },
                        tone = WebSessionBrowserMenuTone.DIAGNOSTICS,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 14.dp, top = 10.dp, end = 14.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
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
private fun DiagnosticCategoryChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    KiyoriCapsuleChip(
        label = label,
        selected = selected,
        onClick = onClick,
        compact = true,
    )
}

@Composable
private fun DiagnosticSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    WebSessionSearchField(
        value,
        onValueChange,
        onClear,
        stringResource(R.string.web_session_diagnostics_search_hint),
        WebSessionBrowserMenuTone.DIAGNOSTICS,
        modifier,
    )
}

@Composable
private fun DiagnosticRow(
    entry: BrowserDiagnosticEntry,
    onCopyEntry: (String) -> Unit,
) {
    var expanded by remember(entry.sequence) { mutableStateOf(false) }
    val mist = kiyoriMistBackdropColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    val locale = LocalConfiguration.current.locales[0]
    val levelColors =
        when (entry.level) {
            BrowserDiagnosticLevel.INFO -> KiyoriSemanticTone.BLUE
            BrowserDiagnosticLevel.WARNING -> KiyoriSemanticTone.ORANGE
            BrowserDiagnosticLevel.ERROR -> KiyoriSemanticTone.RED
        }.resolveColors()
    val hasExpandableContent = entry.details.isNotEmpty() || entry.message.length > 90
    val cardBorder = if (entry.level == BrowserDiagnosticLevel.ERROR) {
        levelColors.icon.copy(alpha = 0.34f)
    } else {
        null
    }
    val cardFill = if (entry.level == BrowserDiagnosticLevel.ERROR) {
        levelColors.container.copy(alpha = 0.24f)
    } else {
        null
    }

    KiyoriGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 14.dp,
        containerColor = cardFill,
        borderColor = cardBorder,
    ) {
        Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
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
                        .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = entry.level.name,
                            color = levelColors.content,
                            style = KiyoriTextStyles.mono(MaterialTheme.typography.labelSmall),
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .background(levelColors.container, KiyoriUiShapes.extraSmall)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        Text(
                            text = entry.category.name,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = KiyoriTextStyles.mono(MaterialTheme.typography.labelSmall),
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .background(mist.sunkenFill, KiyoriUiShapes.extraSmall)
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                        )
                        Text(
                            text = entry.event,
                            color = MaterialTheme.colorScheme.onSurface,
                            style = KiyoriTextStyles.mono(MaterialTheme.typography.bodySmall),
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (entry.repeatCount > 1) {
                            Text(
                                text = "×${entry.repeatCount}",
                                color = levelColors.icon,
                                style = KiyoriTextStyles.tabular(KiyoriTextStyles.mono(MaterialTheme.typography.labelSmall)),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            text = DateFormat.getTimeInstance(DateFormat.SHORT, locale).format(Date(entry.timestamp)),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                        )
                        val copyInteraction = remember { MutableInteractionSource() }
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
                            interactionSource = copyInteraction,
                            modifier = Modifier.size(48.dp).kiyoriPressScale(copyInteraction),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = "复制条目",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (hasExpandableContent) {
                            Icon(
                                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp).padding(end = 2.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (entry.message.isNotBlank()) {
                        Text(
                            text = entry.message,
                            color = MaterialTheme.colorScheme.onSurface,
                            style = KiyoriTextStyles.mono(MaterialTheme.typography.bodySmall),
                            maxLines = if (expanded) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp, end = 6.dp),
                        )
                    }
                    if (expanded || entry.host.isNotBlank()) {
                        Row(
                            modifier = Modifier
                                .padding(top = 5.dp, end = 6.dp)
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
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
                        HorizontalDivider(
                            modifier = Modifier.padding(top = 6.dp, bottom = 6.dp, end = 6.dp),
                            thickness = KiyoriSurfaceTokens.outlineWidth,
                            color = mist.rowDivider,
                        )
                        Surface(
                            modifier = Modifier.fillMaxWidth().padding(end = 6.dp),
                            shape = KiyoriUiShapes.small,
                            color = mist.sunkenFill,
                            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp,
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                entry.details.forEach { (key, value) ->
                                    Text(
                                        text = "$key: $value",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = KiyoriTextStyles.mono(MaterialTheme.typography.labelSmall),
                                    )
                                }
                            }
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
        style = KiyoriTextStyles.mono(MaterialTheme.typography.labelSmall),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

private fun formatDiagnosticCharCount(chars: Long): String =
    when {
        chars >= 1_000_000L -> String.format(Locale.US, "%.1fM 字符", chars / 1_000_000f)
        chars >= 1_000L -> String.format(Locale.US, "%.1fK 字符", chars / 1_000f)
        else -> "$chars 字符"
    }

private fun browserDiagnosticExportFileName(now: Date = Date()): String =
    "kiyori-browser-diagnostics-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(now)}.txt"

private const val DIAGNOSTIC_SHEET_TAG = "BrowserDiagnosticSheet"
