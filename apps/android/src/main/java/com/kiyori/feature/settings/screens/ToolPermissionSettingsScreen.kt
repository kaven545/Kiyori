package com.kiyori.feature.settings.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.ui.components.settings.LocalOpenKiyoriSystemPermissions
import com.kiyori.ui.components.settings.KiyoriSpotFocusScope
import com.kiyori.ui.components.settings.kiyoriSpotAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.data.preferences.AndroidPermissionPreferences
import com.kiyori.data.preferences.RootCommandExecutionMode
import com.kiyori.data.preferences.androidPermissionPreferences
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriGlassCardEdge
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.permissions.PermissionLevel
import com.kiyori.feature.permissions.ToolPermissionSystem
import com.kiyori.feature.permissions.ToolPolicySnapshot
import com.kiyori.ui.components.settings.workspace.AssistantHeading
import com.kiyori.ui.components.settings.workspace.AssistantInlineBanner
import com.kiyori.ui.components.settings.workspace.AssistantNoMatches
import com.kiyori.ui.components.settings.workspace.AssistantSearch
import com.kiyori.ui.components.settings.workspace.AssistantSections
import com.kiyori.ui.components.settings.workspace.AssistantStatusPill
import com.kiyori.ui.components.settings.workspace.KiyoriSettingsChoiceChipsRow
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.runtime.tools.system.AndroidPermissionLevel
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.settings.KiyoriSettingsNavRow
import com.kiyori.ui.components.settings.KiyoriSettingsRowDivider
import com.kiyori.ui.components.settings.KiyoriSettingsSection
import com.kiyori.ui.components.settings.KiyoriSettingsStatusBanner
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolPermissionSettingsScreen(
    navigateBack: () -> Unit,
    onOpenScreenControl: () -> Unit = {},
    initialAnchor: KiyoriSettingsAnchor? = null,
) {
    val context = LocalContext.current
    val settingsColors = LocalKiyoriSettingsColors.current
    val openSystemPermissions = LocalOpenKiyoriSystemPermissions.current
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val toolHandler = remember { AIToolHandler.getInstance(context) }
    val toolPermissionSystem = remember { ToolPermissionSystem.getInstance(context) }
    val scope = rememberCoroutineScope()

    val preferredPermissionLevel by androidPermissionPreferences.preferredPermissionLevelFlow.collectAsState(initial = null)
    val rootExecutionMode by androidPermissionPreferences.rootExecutionModeFlow.collectAsState(initial = RootCommandExecutionMode.AUTO)
    val customSuCommand by androidPermissionPreferences.customSuCommandFlow.collectAsState(
        initial = AndroidPermissionPreferences.DEFAULT_SU_COMMAND,
    )
    var customSuInput by remember(customSuCommand) { mutableStateOf(customSuCommand) }
    var confirmAllowMaster by rememberSaveable { mutableStateOf(false) }
    var anchorConsumed by rememberSaveable(initialAnchor) { mutableStateOf(false) }
    val savedMsg = stringResource(R.string.settings_saved_message)

    val allTools = remember {
        toolHandler
            .getAllToolNames()
            .filterNot { it == "package_proxy" || it == "proxy" || it == "search" }
            .sortedWith(compareBy<String> { it.lowercase(Locale.ROOT) }.thenBy { it })
    }
    val descriptions = remember(allTools) { allTools.associateWith { toolHandler.getToolDescription(it) } }
    var snapshot by remember { mutableStateOf<ToolPolicySnapshot?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var writing by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(allTools, attempt) {
        failed = false
        try {
            toolPermissionSystem.observePolicy(allTools).collect { snapshot = it }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            snapshot = null
            failed = true
        }
    }

    fun writeRule(action: suspend () -> Unit) {
        if (writing || snapshot == null) return
        writing = true
        scope.launch {
            try {
                action()
                editing = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(context.getString(R.string.save_failed))
            } finally {
                writing = false
            }
        }
    }

    KiyoriSpotFocusScope(targetAnchor = initialAnchor) {
    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.kiyori_ai_settings_tool_permissions),
        onBack = navigateBack,
        snackbarHostState = snackbar,
    ) { paddingValues ->
        val policy = snapshot
        if (policy == null) {
            Box(Modifier.fillMaxSize().padding(paddingValues), contentAlignment = Alignment.Center) {
                if (failed) {
                    KiyoriStateMessage(
                        title = stringResource(R.string.assistant_ws_rules_error),
                        icon = Icons.Outlined.ErrorOutline,
                        iconTint = MaterialTheme.colorScheme.error,
                        iconContainerColor = MaterialTheme.colorScheme.errorContainer,
                        action = {
                            FilledTonalButton(
                                onClick = { attempt++ },
                                shape = KiyoriUiShapes.control,
                            ) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.toolbox_retry))
                            }
                        },
                    )
                } else {
                    CircularProgressIndicator()
                }
            }
            return@KiyoriSettingsWorkspacePage
        }
        val levels = PermissionLevel.entries
        val groups = remember(policy) { groupToolPermissionsByLevel(policy.overrides) }
        val visible = remember(query, filter, policy, allTools) {
            val term = query.trim()
            allTools.filter { name ->
                val matches = name.contains(term, ignoreCase = true) ||
                    descriptions[name]?.contains(term, ignoreCase = true) == true
                matches && when (filter) {
                    0 -> true
                    1 -> name in policy.overrides
                    else -> name in groups[levels[filter - 2]].orEmpty()
                }
            }
        }
        LaunchedEffect(initialAnchor, anchorConsumed, visible.size) {
            if (!anchorConsumed && initialAnchor == KiyoriSettingsAnchor.PERMISSION_ROOT) {
                anchorConsumed = true
                // 设备与执行分组在列表末尾
                listState.animateScrollToItem(2 + visible.size)
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(paddingValues),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "global") {
                KiyoriSettingsStatusBanner(
                    title = stringResource(R.string.assistant_ws_policy),
                    subtitle = stringResource(R.string.assistant_ws_policy_note),
                    statusText = permissionLabel(policy.master),
                    tone = permissionTone(policy.master),
                    icon = Icons.Default.Security,
                    loading = writing,
                ) {
                    CompactPermissionLevelSelector(policy.master, !writing) { level ->
                        if (level == policy.master) return@CompactPermissionLevelSelector
                        if (level == PermissionLevel.ALLOW) {
                            confirmAllowMaster = true
                        } else {
                            writeRule { toolPermissionSystem.saveMasterSwitch(level) }
                        }
                    }
                }
            }
            item(key = "tools") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.assistant_ws_exceptions),
                        style = KiyoriTextStyles.eyebrow(MaterialTheme.typography.labelLarge),
                        color = settingsColors.secondaryText,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                    AssistantSearch(query, stringResource(R.string.assistant_ws_rule_search)) {
                        query = it
                        editing = null
                    }
                    AssistantSections(
                        titles = listOf(
                            stringResource(R.string.assistant_ws_all) + " · " + allTools.size,
                            stringResource(R.string.assistant_ws_exceptions) + " · " + policy.overrides.size,
                        ) + levels.map { level -> permissionLabel(level) + " · " + groups[level].orEmpty().size },
                        selected = filter,
                    ) { filter = it; editing = null }
                }
            }
            if (visible.isEmpty()) {
                item { AssistantNoMatches(onReset = { query = ""; filter = 0 }) }
            }
            items(visible, key = { "tool:$it" }) { name ->
                val explicit = policy.overrides[name]
                val effective = policy.effective.getValue(name)
                val isEditing = editing == name
                val effectiveTone = permissionTone(effective)
                val mistColors = kiyoriMistBackdropColors()
                Surface(
                    modifier = Modifier.kiyoriGlassCardEdge(cornerRadius = 20.dp, colors = mistColors),
                    shape = KiyoriUiShapes.groupCard,
                    color = mistColors.cardFill,
                    border = if (isEditing || explicit != null) {
                        BorderStroke(
                            width = 1.dp,
                            color = if (isEditing) {
                                settingsColors.accent.copy(alpha = 0.55f)
                            } else {
                                effectiveTone.resolveColors().icon.copy(alpha = 0.35f)
                            },
                        )
                    } else {
                        null
                    },
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !writing) {
                                    editing = if (isEditing) null else name
                                }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                AssistantHeading(name, descriptions[name])
                                AssistantStatusPill(
                                    text = stringResource(
                                        if (explicit == null) R.string.assistant_ws_automatic else R.string.assistant_ws_explicit,
                                        permissionLabel(effective),
                                    ),
                                    tone = if (explicit == null) null else effectiveTone,
                                    showDot = explicit != null,
                                )
                            }
                            Icon(
                                imageVector = if (isEditing) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = settingsColors.secondaryText,
                            )
                        }
                        AnimatedVisibility(
                            visible = isEditing,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                HorizontalDivider(color = settingsColors.divider, thickness = KiyoriSurfaceTokens.outlineWidth)
                                Spacer(Modifier.height(2.dp))
                                CompactPermissionLevelSelector(explicit, !writing) { level ->
                                    writeRule { toolPermissionSystem.saveToolPermission(name, level) }
                                }
                                if (explicit != null) {
                                    TextButton(
                                        enabled = !writing,
                                        onClick = { writeRule { toolPermissionSystem.clearToolPermission(name) } },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.RestartAlt,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.assistant_ws_inherit))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "device_and_execution") {
                Spacer(Modifier.height(8.dp))
                KiyoriSettingsSection(
                    title = "设备与执行",
                    footer = "系统权限、控屏与 Root 执行均独立于 AI 工具默认放行策略，不会因放行工具而自动提权。",
                    horizontalPadding = 0.dp,
                ) {
                    KiyoriSettingsNavRow(
                        title = "系统权限管理",
                        subtitle = "查看并授权通知、存储、无障碍、Shizuku 与 Root",
                        icon = Icons.Outlined.AdminPanelSettings,
                        tinted = false,
                        onClick = openSystemPermissions,
                    )
                    KiyoriSettingsRowDivider(hasLeadingIcon = true)
                    KiyoriSettingsNavRow(
                        title = stringResource(R.string.agent_row_screen_control),
                        subtitle = "查看主屏与小窗接管条件及识图配置",
                        icon = Icons.Outlined.TouchApp,
                        tinted = false,
                        onClick = onOpenScreenControl,
                    )
                    if (preferredPermissionLevel == AndroidPermissionLevel.ROOT) {
                        KiyoriSettingsRowDivider(hasLeadingIcon = true)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .kiyoriSpotAnchor(KiyoriSettingsAnchor.PERMISSION_ROOT),
                        ) {
                            KiyoriSettingsChoiceChipsRow(
                                title = stringResource(id = R.string.root_execution_mode_title),
                                description = stringResource(id = R.string.root_execution_mode_description),
                                options = listOf(
                                    RootCommandExecutionMode.AUTO to stringResource(R.string.root_execution_mode_auto),
                                    RootCommandExecutionMode.FORCE_LIBSU to stringResource(R.string.root_execution_mode_force_libsu),
                                    RootCommandExecutionMode.FORCE_EXEC to stringResource(R.string.root_execution_mode_force_exec),
                                ),
                                selected = rootExecutionMode,
                                onSelect = { mode ->
                                    scope.launch { androidPermissionPreferences.saveRootExecutionMode(mode) }
                                },
                            )
                            val isSuDirty = customSuInput.trim() != customSuCommand.trim()
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            ) {
                                KiyoriOutlinedTextField(
                                    value = customSuInput,
                                    onValueChange = { customSuInput = it },
                                    label = { Text(stringResource(id = R.string.root_custom_su_command)) },
                                    supportingText = {
                                        Text(
                                            stringResource(
                                                if (isSuDirty) R.string.ki_display_unsaved_hint
                                                else R.string.root_custom_su_command_description,
                                            ),
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    colors = kiyoriSettingsOutlinedTextFieldColors(),
                                    trailingIcon = {
                                        if (isSuDirty) {
                                            IconButton(
                                                onClick = {
                                                    scope.launch {
                                                        androidPermissionPreferences.saveCustomSuCommand(customSuInput)
                                                        snackbar.showSnackbar(savedMsg)
                                                    }
                                                },
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Save,
                                                    contentDescription = stringResource(id = R.string.save),
                                                )
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    } else if (initialAnchor == KiyoriSettingsAnchor.PERMISSION_ROOT) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .kiyoriSpotAnchor(KiyoriSettingsAnchor.PERMISSION_ROOT)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            AssistantInlineBanner(
                                message = "当前执行级别未选择 Root，如需配置 Root 执行模式请先在「系统权限管理」中切换。",
                                tone = KiyoriSemanticTone.ORANGE,
                            )
                        }
                    }
                }
            }
        }
    }
    }

    if (confirmAllowMaster) {
        KiyoriConfirmDialog(
            title = "改为默认允许？",
            message = "默认允许后，符合条件的工具可能直接执行。单项规则和设备权限仍然有效。",
            confirmText = "确认允许",
            destructive = true,
            onConfirm = {
                confirmAllowMaster = false
                writeRule { toolPermissionSystem.saveMasterSwitch(PermissionLevel.ALLOW) }
            },
            onDismiss = { confirmAllowMaster = false },
        )
    }
}

internal fun groupToolPermissionsByLevel(
    overrides: Map<String, PermissionLevel>
): Map<PermissionLevel, Set<String>> =
    PermissionLevel.entries.associateWith { level ->
        overrides.filterValues { it == level }.keys
    }

private fun permissionTone(level: PermissionLevel): KiyoriSemanticTone =
    when (level) {
        PermissionLevel.ALLOW -> KiyoriSemanticTone.GREEN
        PermissionLevel.ASK -> KiyoriSemanticTone.ORANGE
        PermissionLevel.FORBID -> KiyoriSemanticTone.RED
    }

@Composable
private fun permissionLabel(level: PermissionLevel): String =
    stringResource(
        when (level) {
            PermissionLevel.ALLOW -> R.string.permission_level_allow
            PermissionLevel.ASK -> R.string.permission_level_ask
            PermissionLevel.FORBID -> R.string.permission_level_forbid
        }
    )

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompactPermissionLevelSelector(
    selectedLevel: PermissionLevel?,
    enabled: Boolean,
    onLevelSelected: (PermissionLevel) -> Unit,
) {
    val settingsColors = LocalKiyoriSettingsColors.current
    Row(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PermissionLevel.entries.forEach { level ->
            val selected = selectedLevel == level
            val toneColors = permissionTone(level).resolveColors()
            val icon = when (level) {
                PermissionLevel.ALLOW -> Icons.Default.CheckCircle
                PermissionLevel.ASK -> Icons.AutoMirrored.Outlined.HelpOutline
                PermissionLevel.FORBID -> Icons.Default.Block
            }
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clip(KiyoriUiShapes.control)
                    .selectable(selected, enabled, Role.RadioButton) { onLevelSelected(level) },
                shape = KiyoriUiShapes.control,
                color = if (selected) toneColors.container else settingsColors.pageBackground,
                border = BorderStroke(
                    width = if (selected) 1.2.dp else 0.6.dp,
                    color = if (selected) toneColors.icon.copy(alpha = 0.65f) else settingsColors.divider,
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (selected) toneColors.icon else settingsColors.secondaryText,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = permissionLabel(level),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) toneColors.icon else settingsColors.primaryText,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
