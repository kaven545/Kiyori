package com.kiyori.feature.browser

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.defaultTool.websession.userscript.UserscriptExecutionWorld
import com.ai.assistance.operit.core.tools.defaultTool.websession.userscript.UserscriptListItem
import com.ai.assistance.operit.core.tools.defaultTool.websession.userscript.UserscriptPageRuntimeState
import com.ai.assistance.operit.core.tools.defaultTool.websession.userscript.UserscriptPageRuntimeStatus
import com.ai.assistance.operit.core.tools.defaultTool.websession.userscript.UserscriptUnsafeWindowMode
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.browser.userscript.UserscriptPageStatusPolicy
import com.kiyori.runtime.browser.userscript.ui.UserscriptDetailUiState
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriInlineNotice
import com.kiyori.ui.components.KiyoriStatusChip
import com.kiyori.ui.components.KiyoriSwitch
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

private enum class UserscriptDetailTab {
    OVERVIEW,
    RULES,
    PERMISSIONS,
    DEPENDENCIES,
    SOURCE,
    LOGS,
    VERSIONS,
}

@Composable
internal fun WebSessionUserscriptDetail(
    scriptId: Long,
    state: com.kiyori.runtime.browser.userscript.ui.WebSessionUserscriptUiState,
    onLoad: (Long) -> Unit,
    onNavigateBack: () -> Unit,
    onEdit: (Long) -> Unit,
    onSetEnabled: (Long, Boolean) -> Unit,
    onCheckUpdate: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarFeedback = rememberKiyoriSnackbarFeedback()
    val reducedMotion = rememberKiyoriReducedMotion()
    val script = state.installedScripts.firstOrNull { item -> item.id == scriptId }
    val detail = state.details[scriptId]
    var selectedTab by rememberSaveable(scriptId) { mutableStateOf(UserscriptDetailTab.OVERVIEW) }
    var deletePromptVisible by remember { mutableStateOf(false) }
    var exportingSource by remember { mutableStateOf(false) }

    LaunchedEffect(scriptId) {
        onLoad(scriptId)
    }

    val mist = kiyoriMistBackdropColors()
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(mist.sheetFallbackFill),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
        ) {
            WebSessionDrawerHeader(
                title = script?.name ?: stringResource(R.string.web_session_userscript_detail),
                leadingIcon = Icons.Filled.Description,
                tone = WebSessionBrowserMenuTone.PLUGINS,
                countText = script?.version?.let { version -> "v$version" },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { onEdit(scriptId) },
                        enabled = script != null,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = stringResource(R.string.web_session_userscript_edit),
                        )
                    }
                    IconButton(
                        onClick = { onCheckUpdate(scriptId) },
                        enabled = script != null && scriptId !in state.checkingUpdateIds,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.web_session_userscript_check_update),
                        )
                    }
                },
            )

            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                UserscriptDetailTab.entries.forEach { tab ->
                    KiyoriCapsuleChip(
                        label = userscriptDetailTabLabel(tab),
                        selected = selectedTab == tab,
                        compact = true,
                        onClick = { selectedTab = tab },
                    )
                }
            }
            HorizontalDivider(
                thickness = KiyoriSurfaceTokens.outlineWidth,
                color = mist.rowDivider,
            )

            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when {
                    script == null -> {
                        WebSessionEmptyState(
                            icon = Icons.Filled.Warning,
                            title = stringResource(R.string.web_session_userscript_missing),
                            tone = KiyoriSemanticTone.RED,
                        )
                    }
                    detail?.isLoading == true || detail == null -> {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                color = WebSessionBrowserMenuTone.PLUGINS.resolveColors().icon,
                            )
                        }
                    }
                detail.error != null -> {
                    WebSessionEmptyState(
                        icon = Icons.Filled.Warning,
                        title = stringResource(R.string.web_session_userscript_detail_load_failed),
                        message = detail.error,
                        tone = KiyoriSemanticTone.RED,
                    )
                }
                else -> {
                    AnimatedContent(
                        targetState = selectedTab,
                        transitionSpec = {
                            fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)) togetherWith
                                fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion))
                        },
                        label = "userscript_detail_tab",
                    ) { currentTab ->
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            UserscriptDetailContent(
                                tab = currentTab,
                                script = script,
                                detail = detail,
                                runtimeStatus = state.currentPageStatuses[scriptId],
                                runtimeAllowed = state.userScriptsAllowed,
                                currentPageUrl = state.currentPageUrl,
                                runtimeSupported = state.supportState.isSupported,
                                runtimeUnsupportedReason = state.supportState.reason,
                                logs =
                                    state.recentLogs.filter { log ->
                                        log.userscriptId == scriptId
                                    },
                                onSetEnabled = { enabled -> onSetEnabled(scriptId, enabled) },
                                onDelete = { deletePromptVisible = true },
                                exportingSource = exportingSource,
                                onFeedback = snackbarFeedback::show,
                                onExportSource = {
                                    val currentScript = requireNotNull(script)
                                    val source = requireNotNull(detail.activeSource)
                                    exportingSource = true
                                    coroutineScope.launch {
                                        UserscriptSourceExportHelper
                                            .export(
                                                context = context,
                                                scriptName = currentScript.name,
                                                source = source,
                                            )
                                            .onSuccess { path ->
                                                snackbarFeedback.show(
                                                    "${resources.getString(R.string.export_success)}\n$path",
                                                )
                                            }
                                            .onFailure { error ->
                                                AppLogger.e(
                                                    "WebSessionUserscriptDetail",
                                                    "Failed to export userscript source for $scriptId",
                                                    error,
                                                )
                                                snackbarFeedback.show(
                                                    resources.getString(
                                                        R.string.toast_operation_failed,
                                                        error.toString(),
                                                    ),
                                                )
                                            }
                                        exportingSource = false
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
        SnackbarHost(
            hostState = snackbarFeedback.hostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }

    if (deletePromptVisible) {
        KiyoriAlertDialog(
            onDismissRequest = { deletePromptVisible = false },
            title = {
                Text(
                    stringResource(R.string.web_session_userscript_delete),
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = { Text(stringResource(R.string.web_session_userscript_delete_detail_message)) },
            dismissButton = {
                KiyoriDialogDismissButton(
                    text = stringResource(R.string.cancel),
                    onClick = { deletePromptVisible = false },
                )
            },
            confirmButton = {
                KiyoriDialogConfirmButton(
                    text = stringResource(R.string.web_session_userscript_delete),
                    destructive = true,
                    onClick = {
                        deletePromptVisible = false
                        onDelete(scriptId)
                        onNavigateBack()
                    },
                )
            },
        )
    }
}

@Composable
private fun UserscriptDetailContent(
    tab: UserscriptDetailTab,
    script: UserscriptListItem,
    detail: UserscriptDetailUiState,
    runtimeStatus: UserscriptPageRuntimeStatus?,
    runtimeAllowed: Boolean,
    currentPageUrl: String?,
    runtimeSupported: Boolean,
    runtimeUnsupportedReason: String?,
    logs: List<com.ai.assistance.operit.core.tools.defaultTool.websession.userscript.UserscriptLogItem>,
    onSetEnabled: (Boolean) -> Unit,
    onDelete: () -> Unit,
    exportingSource: Boolean,
    onFeedback: (String) -> Unit,
    onExportSource: () -> Unit,
) {
    when (tab) {
        UserscriptDetailTab.OVERVIEW -> {
            val mist = kiyoriMistBackdropColors()
            val pluginColors = WebSessionBrowserMenuTone.PLUGINS.resolveColors()
            val status =
                runtimeStatus
                    ?: UserscriptPageStatusPolicy.resolve(
                        script = script,
                        userScriptsAllowed = runtimeAllowed,
                        pageUrl = currentPageUrl,
                        runtimeSupported = runtimeSupported,
                        runtimeUnsupportedReason = runtimeUnsupportedReason,
                    )
            val statusTone =
                when (status.state) {
                    UserscriptPageRuntimeState.ERROR,
                    UserscriptPageRuntimeState.UNSUPPORTED -> KiyoriSemanticTone.RED
                    UserscriptPageRuntimeState.SUCCESS -> KiyoriSemanticTone.GREEN
                    UserscriptPageRuntimeState.RUNNING -> KiyoriSemanticTone.BLUE
                    UserscriptPageRuntimeState.PERMISSION_REQUIRED,
                    UserscriptPageRuntimeState.MATCHED,
                    UserscriptPageRuntimeState.QUEUED -> KiyoriSemanticTone.ORANGE
                    else -> null
                }
            KiyoriGlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(14.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = script.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.semantics { heading() },
                            )
                            KiyoriStatusChip(
                                text = userscriptStatusLabel(status.state),
                                tone = statusTone,
                                showDot = true,
                            )
                            status.detail?.takeIf(String::isNotBlank)?.let { statusDetail ->
                                Text(
                                    text = statusDetail,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        KiyoriSwitch(
                            checked = script.enabled,
                            onCheckedChange = onSetEnabled,
                            enabled = script.blockedReasons.isEmpty(),
                            accentColor = pluginColors.icon,
                        )
                    }
                    script.description?.takeIf(String::isNotBlank)?.let { description ->
                        Text(
                            text = description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    HorizontalDivider(
                        thickness = KiyoriSurfaceTokens.outlineWidth,
                        color = mist.rowDivider,
                    )
                    DetailValue(stringResource(R.string.web_session_userscript_version), script.version)
                    DetailValue(
                        stringResource(R.string.web_session_userscript_source),
                        script.sourceDisplay ?: script.sourceUrl ?: "-",
                    )
                    DetailValue(
                        stringResource(R.string.web_session_userscript_installed_at),
                        formatTimestamp(script.installedAt),
                    )
                    DetailValue(
                        stringResource(R.string.web_session_userscript_updated_at),
                        formatTimestamp(script.updatedAt),
                    )
                    detail.draft?.let { draft ->
                        KiyoriInlineNotice(
                            title =
                                stringResource(
                                    R.string.web_session_userscript_unapplied_draft,
                                    formatTimestamp(draft.updatedAt),
                                ),
                            icon = Icons.Outlined.Edit,
                            tone = KiyoriSemanticTone.ORANGE,
                        )
                    }
                    OutlinedButton(
                        onClick = onDelete,
                        shape = KiyoriUiShapes.control,
                        border = BorderStroke(
                            KiyoriSurfaceTokens.outlineWidth,
                            MaterialTheme.colorScheme.error.copy(alpha = 0.42f),
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.web_session_userscript_delete), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        UserscriptDetailTab.RULES -> {
            DetailListCard(stringResource(R.string.web_session_userscript_matches), script.matches + script.includes)
            DetailListCard(stringResource(R.string.web_session_userscript_excludes), script.excludes + script.excludeMatches)
            DetailValueCard(
                stringResource(R.string.web_session_userscript_run_at),
                script.runAt.rawValue,
            )
            DetailValueCard(
                stringResource(R.string.web_session_userscript_inject_into),
                script.injectInto.rawValue,
            )
            script.runIn?.takeIf(String::isNotBlank)?.let { runIn ->
                DetailValueCard(
                    stringResource(R.string.web_session_userscript_run_in),
                    runIn,
                )
            }
            DetailValueCard(
                stringResource(R.string.web_session_userscript_no_frames),
                if (script.noFrames) {
                    stringResource(R.string.yes)
                } else {
                    stringResource(R.string.no)
                },
            )
        }

        UserscriptDetailTab.PERMISSIONS -> {
            script.executionWorld?.let { world ->
                DetailValueCard(
                    stringResource(R.string.web_session_userscript_execution_world),
                    when (world) {
                        UserscriptExecutionWorld.PAGE ->
                            stringResource(R.string.web_session_userscript_execution_world_page)
                        UserscriptExecutionWorld.ISOLATED ->
                            stringResource(R.string.web_session_userscript_execution_world_isolated)
                    },
                )
            }
            if (script.unsafeWindowMode != UserscriptUnsafeWindowMode.NONE) {
                DetailValueCard(
                    stringResource(R.string.web_session_userscript_page_context_access),
                    when (script.unsafeWindowMode) {
                        UserscriptUnsafeWindowMode.DIRECT_PAGE ->
                            stringResource(R.string.web_session_userscript_page_context_direct)
                        UserscriptUnsafeWindowMode.ISOLATED_PAGE_BRIDGE ->
                            stringResource(R.string.web_session_userscript_page_context_bridge)
                        UserscriptUnsafeWindowMode.NONE -> "-"
                    },
                )
            }
            DetailListCard(stringResource(R.string.web_session_userscript_grants), script.grants)
            DetailListCard(stringResource(R.string.web_session_userscript_connects), script.connects)
            if (script.unknownGrants.isNotEmpty()) {
                DetailListCard(
                    stringResource(R.string.web_session_userscript_unknown_grants_label),
                    script.unknownGrants,
                    error = true,
                )
            }
            if (script.blockedReasons.isNotEmpty()) {
                DetailListCard(
                    stringResource(R.string.web_session_userscript_blocked_reasons_label),
                    script.blockedReasons,
                    error = true,
                )
            }
        }

        UserscriptDetailTab.DEPENDENCIES -> {
            DetailListCard(
                stringResource(R.string.web_session_userscript_requires),
                script.requires.map { entry -> entry.url },
            )
            DetailListCard(
                stringResource(R.string.web_session_userscript_resources),
                script.resources.map { entry -> "${entry.name} → ${entry.url}" },
            )
        }

        UserscriptDetailTab.SOURCE -> {
            val mist = kiyoriMistBackdropColors()
            KiyoriGlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(12.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onExportSource,
                        enabled = detail.activeSource?.isNotBlank() == true && !exportingSource,
                        shape = KiyoriUiShapes.control,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FileDownload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.export), fontWeight = FontWeight.Medium)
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
                            Text(
                                text = detail.activeSource.orEmpty(),
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                }
            }
        }

        UserscriptDetailTab.LOGS -> {
            if (logs.isEmpty()) {
                WebSessionEmptyState(
                    icon = Icons.Filled.Description,
                    title = stringResource(R.string.web_session_userscript_logs_empty),
                    tone = WebSessionBrowserMenuTone.PLUGINS,
                )
            } else {
                logs.forEach { log ->
                    UserscriptLogCard(log = log, scriptName = script.name, onFeedback = onFeedback)
                }
            }
        }

        UserscriptDetailTab.VERSIONS -> {
            if (detail.revisions.isEmpty()) {
                WebSessionEmptyState(
                    icon = Icons.Filled.Code,
                    title = stringResource(R.string.web_session_userscript_versions_empty),
                    tone = WebSessionBrowserMenuTone.PLUGINS,
                )
            } else {
                detail.revisions.forEach { revision ->
                    WebSessionItemCard(
                        highlighted = revision.active,
                        highlightTone = WebSessionBrowserMenuTone.PLUGINS,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text =
                                        stringResource(
                                            R.string.web_session_userscript_revision_title,
                                            revision.revisionNumber,
                                            revision.version,
                                        ),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                if (revision.active) {
                                    KiyoriStatusChip(
                                        text = stringResource(R.string.web_session_userscript_revision_active),
                                        tone = KiyoriSemanticTone.GREEN,
                                        showDot = true,
                                    )
                                }
                            }
                            Text(
                                text =
                                    listOf(
                                        revision.sourceHash.take(12),
                                        formatTimestamp(revision.createdAt),
                                    ).filter(String::isNotBlank).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailListCard(
    title: String,
    values: List<String>,
    error: Boolean = false,
) {
    DetailValueCard(
        title = title,
        value = values.joinToString("\n").ifBlank { "-" },
        error = error,
    )
}

@Composable
private fun DetailValueCard(
    title: String,
    value: String,
    error: Boolean = false,
) {
    WebSessionItemCard(
        highlighted = error,
        highlightTone = KiyoriSemanticTone.RED,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            DetailValue(title, value, error)
        }
    }
}

@Composable
private fun DetailValue(
    title: String,
    value: String,
    error: Boolean = false,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.semantics { heading() },
        color =
            if (error) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.primary
            },
    )
    Text(
        text = value,
        style = MaterialTheme.typography.bodySmall,
        color =
            if (error) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
    )
}

@Composable
private fun userscriptDetailTabLabel(tab: UserscriptDetailTab): String =
    when (tab) {
        UserscriptDetailTab.OVERVIEW -> stringResource(R.string.web_session_userscript_detail_overview)
        UserscriptDetailTab.RULES -> stringResource(R.string.web_session_userscript_detail_rules)
        UserscriptDetailTab.PERMISSIONS -> stringResource(R.string.web_session_userscript_detail_permissions)
        UserscriptDetailTab.DEPENDENCIES -> stringResource(R.string.web_session_userscript_detail_dependencies)
        UserscriptDetailTab.SOURCE -> stringResource(R.string.web_session_userscript_detail_source)
        UserscriptDetailTab.LOGS -> stringResource(R.string.web_session_userscript_logs)
        UserscriptDetailTab.VERSIONS -> stringResource(R.string.web_session_userscript_detail_versions)
    }

private fun formatTimestamp(timestamp: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(timestamp))
