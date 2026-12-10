package com.ai.assistance.operit.ui.error

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import com.ai.assistance.operit.R
import com.ai.assistance.operit.util.crash.CrashReportStatus
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CrashReportScreen(
    loadState: CrashReportLoadState,
    isPlayer: Boolean,
    operation: CrashReportOperation?,
    notice: CrashReportNotice?,
    onRetry: () -> Unit,
    onRestart: () -> Unit,
    onReturn: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onExportLogs: () -> Unit,
    onDismissNotice: () -> Unit,
) {
    val report = (loadState as? CrashReportLoadState.Ready)?.details
    val actions: @Composable () -> Unit = {
        RecoveryCard(
            isPlayer = isPlayer,
            report = report,
            loadingReport = loadState == CrashReportLoadState.Loading,
            enabled = operation == null,
            onRestart = onRestart,
            onReturn = onReturn,
        )
        DiagnosticActions(report != null, operation == null, onCopy, onShare, onSave, onExportLogs)
        operation?.let {
            val message = when (it) {
                CrashReportOperation.CHOOSING_DESTINATION -> R.string.crash_report_choosing
                CrashReportOperation.SAVING_REPORT -> R.string.crash_report_saving
                CrashReportOperation.EXPORTING_LOGS -> R.string.crash_report_exporting_logs
                CrashReportOperation.RECOVERING -> R.string.crash_report_recovering
            }
            ReportProgress(stringResource(message))
        }
        notice?.let { DiagnosticNotice(it, onDismissNotice) }
    }
    val details: @Composable () -> Unit = {
        when (loadState) {
            CrashReportLoadState.Loading -> ReportProgress(stringResource(R.string.crash_report_loading))
            CrashReportLoadState.Missing -> DetailMessage(stringResource(R.string.crash_report_missing))
            CrashReportLoadState.Failed -> DetailMessage(
                message = stringResource(R.string.crash_report_read_error),
                onRetry = onRetry,
            )
            is CrashReportLoadState.Ready -> ReportEvidence(loadState.details)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(title = {
                Text(
                    stringResource(R.string.title_activity_crash_report),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            })
        },
    ) { insets ->
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.TopCenter,
        ) {
            val wide = maxWidth >= 760.dp && LocalDensity.current.fontScale <= 1.3f
            val page = Modifier.widthIn(max = 1120.dp).fillMaxWidth()
                .padding(horizontal = if (wide) 24.dp else 16.dp, vertical = 12.dp)
            if (wide) {
                Row(page, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Column(Modifier.weight(0.85f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        actions()
                    }
                    Column(Modifier.weight(1.15f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        details()
                    }
                }
            } else {
                Column(page, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    actions()
                    details()
                }
            }
        }
    }
}

@Composable
private fun RecoveryCard(
    isPlayer: Boolean,
    report: CrashReportDetails?,
    loadingReport: Boolean,
    enabled: Boolean,
    onRestart: () -> Unit,
    onReturn: () -> Unit,
) {
    val canRestart = !isPlayer || report?.restartPlayerGeneration != null
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.ErrorOutline, contentDescription = null, modifier = Modifier.size(32.dp))
            Text(
                stringResource(if (isPlayer) R.string.crash_report_player_title else R.string.crash_report_app_title),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                stringResource(if (isPlayer) R.string.crash_report_player_header else R.string.crash_report_header),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (canRestart) {
                Button(
                    onClick = onRestart,
                    enabled = enabled && !loadingReport,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                    Text(stringResource(
                        if (isPlayer) R.string.crash_report_restart_player_button else R.string.crash_report_restart_button,
                    ))
                }
            }
            if (isPlayer) {
                if (!canRestart && !loadingReport) {
                    Text(stringResource(R.string.crash_report_player_unavailable), style = MaterialTheme.typography.bodyMedium)
                }
                FilledTonalButton(onClick = onReturn, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.crash_report_return_button))
                }
            }
        }
    }
}

@Composable
private fun DiagnosticActions(
    hasReport: Boolean,
    enabled: Boolean,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onExportLogs: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeading(stringResource(R.string.crash_report_diagnostics))
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column {
                if (hasReport) {
                    DiagnosticAction(R.string.crash_report_copy_button, Icons.Outlined.ContentCopy, enabled, onCopy)
                    ActionDivider()
                    DiagnosticAction(R.string.crash_report_share, Icons.Outlined.Share, enabled, onShare)
                    ActionDivider()
                    DiagnosticAction(R.string.crash_report_export_button, Icons.Outlined.Save, enabled, onSave)
                    ActionDivider()
                }
                DiagnosticAction(R.string.crash_report_export_logs_button, Icons.Outlined.Description, enabled, onExportLogs)
            }
        }
    }
}

@Composable
private fun DiagnosticAction(label: Int, icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    val color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    ListItem(
        leadingContent = { Icon(icon, contentDescription = null) },
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            headlineColor = color,
            leadingIconColor = color,
        ),
        modifier = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    ) {
        Text(stringResource(label))
    }
}

@Composable
private fun ActionDivider() {
    HorizontalDivider(Modifier.padding(start = 56.dp, end = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun DiagnosticNotice(notice: CrashReportNotice, onDismiss: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (notice.isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        contentColor = if (notice.isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            SelectionContainer(Modifier.weight(1f)) {
                Text(
                    notice.message,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.crash_report_dismiss))
            }
        }
    }
}

@Composable
private fun ReportProgress(message: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(message, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
private fun DetailMessage(message: String, onRetry: (() -> Unit)? = null) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (onRetry != null) {
                TextButton(onClick = onRetry) { Text(stringResource(R.string.crash_report_retry)) }
            }
        }
    }
}

@Composable
private fun ReportEvidence(details: CrashReportDetails) {
    val record = details.record
    val configuration = LocalConfiguration.current
    val locale = ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    val localTime = remember(record.createdAtEpochMs, locale) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM, locale)
            .format(Date(record.createdAtEpochMs))
    }
    SectionHeading(stringResource(R.string.crash_report_details_title))
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        SelectionContainer {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ReportField(R.string.crash_report_time, localTime)
                ReportField(R.string.crash_report_process, "${details.process} · PID ${record.processId}")
                ReportField(
                    R.string.crash_report_status,
                    stringResource(when (record.status) {
                        CrashReportStatus.PENDING -> R.string.crash_report_pending
                        CrashReportStatus.DISPLAYED -> R.string.crash_report_displayed
                        CrashReportStatus.RESOLVED -> R.string.crash_report_resolved
                    }),
                )
                ReportField(R.string.crash_report_id, record.reportId)
                details.thread?.takeIf(String::isNotBlank)?.let { ReportField(R.string.crash_report_thread, it) }
                record.runtimeGeneration?.let { ReportField(R.string.crash_report_generation, it.toString()) }
            }
        }
    }

    if (details.exception.isNotBlank()) {
        EvidencePanel(
            title = stringResource(R.string.crash_report_stack),
            text = details.exception,
            preview = details.exception.lineSequence().firstOrNull(String::isNotBlank)?.take(220),
        )
    }
    val exitDetails = buildList {
        record.exitReason?.let { add(stringResource(R.string.crash_report_exit_reason, it)) }
        record.exitStatus?.let { add(stringResource(R.string.crash_report_exit_status, it)) }
        record.processImportance?.let { add(stringResource(R.string.crash_report_importance, it)) }
        details.exitDescription?.takeIf(String::isNotBlank)?.let { add(it) }
        details.processState?.takeIf(String::isNotBlank)?.let { add(it) }
    }
    if (exitDetails.isNotEmpty()) {
        EvidencePanel(stringResource(R.string.crash_report_exit), exitDetails.joinToString("\n"))
    }
    if (details.playerJournal.isNotBlank()) {
        EvidencePanel(stringResource(R.string.crash_report_journal), details.playerJournal)
    }
    if (details.attachmentNames.isNotEmpty()) {
        EvidencePanel(stringResource(R.string.crash_report_attachments), details.attachmentNames.joinToString("\n"))
    }
}

@Composable
private fun ReportField(label: Int, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(label), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text,
        modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
private fun EvidencePanel(title: String, text: String, preview: String? = null) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val reducedMotion = rememberKiyoriReducedMotion()
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "crashEvidenceChevron",
    )
    val state = stringResource(if (expanded) R.string.crash_report_expanded else R.string.crash_report_collapsed)
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            ListItem(
                supportingContent = if (!expanded && preview != null) ({ Text(preview) }) else null,
                trailingContent = {
                    Icon(
                        imageVector = Icons.Default.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.rotate(chevronRotation),
                    )
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .semantics { stateDescription = state },
            ) {
                Text(title)
            }
            AnimatedVisibility(
                visible = expanded,
                enter = KiyoriMotion.panelEnter(reducedMotion),
                exit = KiyoriMotion.panelExit(reducedMotion),
            ) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SelectionContainer {
                        Text(
                            text,
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                textDirection = TextDirection.ContentOrLtr,
                            ),
                        )
                    }
                }
            }
        }
    }
}
