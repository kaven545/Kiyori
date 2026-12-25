package com.kiyori.feature.chat.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.kiyori.ui.chat.subagentPermissionLabel
import com.kiyori.ui.components.KiyoriOutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.ai.assistance.operit.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.model.ModelConfigData
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.ui.components.settings.kiyoriSpotAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.data.agent.SubagentApprovalMode
import com.kiyori.data.agent.SubagentModelRoute
import com.kiyori.data.agent.SubagentModelSelectionResult
import com.kiyori.data.agent.SubagentPermissionProfile
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSubagentIcons
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriLazyListScrollHandle
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ModelCandidateRow(
    val route: SubagentModelRoute,
    val modelName: String,
    val configName: String,
    val providerName: String,
    val available: Boolean,
)

private data class ModelCandidateGroup(
    val key: String,
    val title: String,
    val rows: List<ModelCandidateRow>,
)

@Composable
fun SubagentSettingsDrawer(
    onDismiss: () -> Unit,
) {
    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = stringResource(R.string.subagent_settings_title),
            onClose = dismissDrawer,
            scrollableContent = false,
            compact = true,
            showScrollHandle = false,
        ) {
            SubagentSettingsContent(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
fun SubagentSettingsContent(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    initialAnchor: KiyoriSettingsAnchor? = null,
) {
    val context = LocalContext.current
    val apiPreferences = remember(context) { ApiPreferences.getInstance(context.applicationContext) }
    val modelConfigManager = remember(context) { ModelConfigManager(context.applicationContext) }
    val scope = rememberCoroutineScope()

    val maxDepth by apiPreferences.subagentMaxDepthFlow.collectAsState(
        initial = ApiPreferences.DEFAULT_SUBAGENT_MAX_DEPTH,
    )
    val maxConcurrent by apiPreferences.subagentMaxConcurrentFlow.collectAsState(
        initial = ApiPreferences.DEFAULT_SUBAGENT_MAX_CONCURRENT,
    )
    val defaultPermissionWire by apiPreferences.subagentDefaultPermissionProfileFlow.collectAsState(
        initial = ApiPreferences.DEFAULT_SUBAGENT_PERMISSION_PROFILE,
    )
    val defaultApprovalWire by apiPreferences.subagentDefaultApprovalModeFlow.collectAsState(
        initial = ApiPreferences.DEFAULT_SUBAGENT_APPROVAL_MODE,
    )
    val allowNestedDelegation by apiPreferences.subagentAllowNestedDelegationFlow.collectAsState(
        initial = ApiPreferences.DEFAULT_SUBAGENT_ALLOW_NESTED_DELEGATION,
    )
    val askWritesOnlyReadExempt by apiPreferences.subagentAskWritesOnlyReadExemptFlow.collectAsState(
        initial = ApiPreferences.DEFAULT_SUBAGENT_ASK_WRITES_ONLY_READ_EXEMPT,
    )
    val maxStepsPerTurn by apiPreferences.subagentMaxStepsPerTurnFlow.collectAsState(
        initial = ApiPreferences.DEFAULT_SUBAGENT_MAX_STEPS,
    )
    val maxTokensPerTurn by apiPreferences.subagentMaxTokensPerTurnFlow.collectAsState(
        initial = ApiPreferences.DEFAULT_SUBAGENT_MAX_TOKENS,
    )
    val timeoutSecondsPerTurn by apiPreferences.subagentTimeoutSecondsPerTurnFlow.collectAsState(
        initial = ApiPreferences.DEFAULT_SUBAGENT_TIMEOUT_SECONDS,
    )
    val loopBreakerEnabled by apiPreferences.subagentLoopBreakerEnabledFlow.collectAsState(
        initial = ApiPreferences.DEFAULT_SUBAGENT_LOOP_BREAKER_ENABLED,
    )
    val defaultProfile = remember(defaultPermissionWire) { SubagentPermissionProfile.parse(defaultPermissionWire) }
    val defaultApproval = remember(defaultApprovalWire) { SubagentApprovalMode.parse(defaultApprovalWire) }
    val modelSelectionEnabled by apiPreferences.subagentModelSelectionEnabledFlow.collectAsState(
        initial = ApiPreferences.DEFAULT_SUBAGENT_MODEL_SELECTION_ENABLED,
    )
    val allowedModelsJson by apiPreferences.subagentAllowedModelsJsonFlow.collectAsState(initial = "[]")
    val allowedRoutes = remember(allowedModelsJson) { SubagentModelRoute.parseList(allowedModelsJson) }
    val allowedKeys = remember(allowedRoutes) { allowedRoutes.map { it.routeKey }.toSet() }

    // 对标 dsh-Go：首次开启但白名单为空时进入待选态，直到勾选第一个模型才原子落盘 enabled=true。
    var pendingEnable by remember { mutableStateOf(false) }
    var inlineNote by remember { mutableStateOf<String?>(null) }
    var modelConfigs by remember { mutableStateOf<List<ModelConfigData>>(emptyList()) }

    val configIds by modelConfigManager.configListFlow.collectAsState(initial = emptyList())
    LaunchedEffect(configIds) {
        modelConfigs = withContext(Dispatchers.IO) {
            configIds.mapNotNull { id ->
                runCatching { modelConfigManager.getModelConfig(id) }.getOrNull()
            }
        }
    }

    val effectiveSwitchOn = modelSelectionEnabled || pendingEnable
    val availableRouteKeys = remember(modelConfigs) {
        modelConfigs.flatMap { config ->
            config.modelName.split(",").map { it.trim() }.mapIndexedNotNull { index, modelName ->
                if (modelName.isEmpty()) null else SubagentModelRoute(config.id, index).routeKey
            }
        }.toSet()
    }
    val selectedAvailableCount = allowedRoutes.count { it.routeKey in availableRouteKeys }
    val candidateGroups = remember(modelConfigs, allowedRoutes) {
        buildCandidateGroups(modelConfigs, allowedRoutes)
    }

    val listState = rememberLazyListState()
    var anchorScrolled by rememberSaveable(initialAnchor) { mutableStateOf(false) }
    LaunchedEffect(initialAnchor, anchorScrolled) {
        if (!anchorScrolled && initialAnchor == KiyoriSettingsAnchor.SUBAGENT_LIMITS) {
            anchorScrolled = true
            listState.animateScrollToItem(0)
        }
    }
    val surfaces = kiyoriSurfaceColors()
    val onToggleModelSelection: (Boolean) -> Unit = { next ->
        inlineNote = null
        if (next) {
            if (selectedAvailableCount == 0) {
                pendingEnable = true
            } else {
                pendingEnable = false
                scope.launch {
                    val result = apiPreferences.setSubagentModelSelectionEnabled(
                        enabled = true,
                        validRouteKeys = availableRouteKeys,
                    )
                    if (result == SubagentModelSelectionResult.REJECTED_NO_AVAILABLE) {
                        pendingEnable = true
                        inlineNote = context.getString(R.string.subagent_settings_no_available_model)
                    }
                }
            }
        } else {
            pendingEnable = false
            if (modelSelectionEnabled) {
                scope.launch {
                    apiPreferences.setSubagentModelSelectionEnabled(
                        enabled = false,
                        validRouteKeys = availableRouteKeys,
                    )
                }
            }
        }
    }

    Box(modifier = modifier) {
        LazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            item(key = "limits") {
                Surface(
                    modifier = Modifier.kiyoriSpotAnchor(KiyoriSettingsAnchor.SUBAGENT_LIMITS, cornerRadius = 16.dp),
                    shape = KiyoriUiShapes.card,
                    color = surfaces.card,
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.subagent_settings_limits_section),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        SegmentedIntSelector(
                            title = stringResource(R.string.subagent_settings_max_depth_title),
                            subtitle = stringResource(R.string.subagent_settings_max_depth_subtitle),
                            options = listOf(1, 2, 3, 4),
                            selected = maxDepth,
                            suffix = stringResource(R.string.subagent_settings_max_depth_unit),
                            customRange = ApiPreferences.MIN_SUBAGENT_MAX_DEPTH..ApiPreferences.MAX_SUBAGENT_MAX_DEPTH,
                            onSelect = { depth ->
                                scope.launch { apiPreferences.saveSubagentMaxDepth(depth) }
                            },
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                        SegmentedIntSelector(
                            title = stringResource(R.string.subagent_settings_max_concurrent_title),
                            subtitle = stringResource(R.string.subagent_settings_max_concurrent_subtitle),
                            options = listOf(1, 2, 3, 5),
                            selected = maxConcurrent,
                            suffix = stringResource(R.string.subagent_settings_max_concurrent_unit),
                            customRange = ApiPreferences.MIN_SUBAGENT_MAX_CONCURRENT..ApiPreferences.MAX_SUBAGENT_MAX_CONCURRENT,
                            onSelect = { limit ->
                                scope.launch { apiPreferences.saveSubagentMaxConcurrent(limit) }
                            },
                        )
                    }
                }
            }

            item(key = "permission_defaults") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = surfaces.card,
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.subagent_settings_permission_section),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            text = stringResource(R.string.subagent_settings_permission_section_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = stringResource(R.string.subagent_settings_default_profile),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                SubagentPermissionProfile.entries.forEach { profile ->
                                    val label = subagentPermissionLabel(profile)
                                    val selected = defaultProfile == profile
                                    Surface(
                                        onClick = {
                                            scope.launch { apiPreferences.saveSubagentDefaultPermissionProfile(profile.wire) }
                                        },
                                        shape = KiyoriUiShapes.control,
                                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(
                                            width = if (selected) 1.dp else 0.75.dp,
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                        ),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = when (defaultProfile) {
                                    SubagentPermissionProfile.NO_TOOLS -> stringResource(R.string.subagent_settings_profile_no_tools_hint)
                                    SubagentPermissionProfile.READ_ONLY -> stringResource(R.string.subagent_settings_profile_read_only_hint)
                                    SubagentPermissionProfile.WORKSPACE_WRITE -> stringResource(R.string.subagent_workspace_hint)
                                    SubagentPermissionProfile.FULL -> stringResource(R.string.subagent_settings_profile_full_hint)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = stringResource(R.string.subagent_settings_default_approval),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val approvalOptions = listOf(
                                SubagentApprovalMode.INHERIT to stringResource(R.string.subagent_approval_inherit),
                                SubagentApprovalMode.ASK_WRITES_ONLY to stringResource(R.string.subagent_approval_ask_writes_only),
                                SubagentApprovalMode.AUTO_ALLOW to stringResource(R.string.subagent_approval_auto_allow),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                approvalOptions.forEach { (mode, label) ->
                                    val selected = defaultApproval == mode
                                    Surface(
                                        onClick = {
                                            scope.launch { apiPreferences.saveSubagentDefaultApprovalMode(mode.wire) }
                                        },
                                        shape = KiyoriUiShapes.control,
                                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(
                                            width = if (selected) 1.dp else 0.75.dp,
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                        ),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = when (defaultApproval) {
                                    SubagentApprovalMode.INHERIT -> stringResource(R.string.subagent_settings_approval_inherit_hint)
                                    SubagentApprovalMode.ASK_WRITES_ONLY -> stringResource(R.string.subagent_settings_approval_ask_writes_hint)
                                    SubagentApprovalMode.AUTO_ALLOW -> stringResource(R.string.subagent_auto_hint)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(KiyoriUiShapes.control)
                                    .toggleable(
                                        value = askWritesOnlyReadExempt,
                                        role = Role.Switch,
                                        onValueChange = { next ->
                                            scope.launch { apiPreferences.saveSubagentAskWritesOnlyReadExempt(next) }
                                        },
                                    )
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.subagent_exempt),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        text = stringResource(R.string.subagent_exempt_hint),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                com.kiyori.ui.components.KiyoriSwitch(
                                    checked = askWritesOnlyReadExempt,
                                    onCheckedChange = null,
                                )
                            }
                        }
                    }
                }
            }

            item(key = "guardrail_settings") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = surfaces.card,
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.subagent_limits),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KiyoriUiShapes.control)
                                .toggleable(
                                    value = allowNestedDelegation,
                                    role = Role.Switch,
                                    onValueChange = { next ->
                                        scope.launch { apiPreferences.saveSubagentAllowNestedDelegation(next) }
                                    },
                                )
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.subagent_delegate),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = stringResource(R.string.subagent_delegate_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            com.kiyori.ui.components.KiyoriSwitch(
                                checked = allowNestedDelegation,
                                onCheckedChange = null,
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KiyoriUiShapes.control)
                                .toggleable(
                                    value = loopBreakerEnabled,
                                    role = Role.Switch,
                                    onValueChange = { next ->
                                        scope.launch { apiPreferences.saveSubagentLoopBreakerEnabled(next) }
                                    },
                                )
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.subagent_breaker),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = stringResource(R.string.subagent_breaker_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            com.kiyori.ui.components.KiyoriSwitch(
                                checked = loopBreakerEnabled,
                                onCheckedChange = null,
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                        SegmentedIntSelector(
                            title = stringResource(R.string.subagent_step_limit),
                            subtitle = stringResource(R.string.subagent_step_hint),
                            options = listOf(8, 12, 18, 24),
                            selected = maxStepsPerTurn,
                            suffix = "",
                            customRange = ApiPreferences.MIN_SUBAGENT_MAX_STEPS..ApiPreferences.MAX_SUBAGENT_MAX_STEPS,
                            onSelect = { steps ->
                                scope.launch { apiPreferences.saveSubagentMaxStepsPerTurn(steps) }
                            },
                        )

                        SegmentedIntSelector(
                            title = stringResource(R.string.subagent_token_limit),
                            subtitle = stringResource(R.string.subagent_token_hint),
                            options = listOf(60, 120, 200, 300),
                            selected = maxTokensPerTurn / 1000,
                            suffix = "K",
                            customRange = (ApiPreferences.MIN_SUBAGENT_MAX_TOKENS / 1000)..(ApiPreferences.MAX_SUBAGENT_MAX_TOKENS / 1000),
                            onSelect = { kTokens ->
                                scope.launch { apiPreferences.saveSubagentMaxTokensPerTurn(kTokens * 1000) }
                            },
                        )

                        SegmentedIntSelector(
                            title = stringResource(R.string.subagent_timeout_limit),
                            subtitle = stringResource(R.string.subagent_timeout_hint),
                            options = listOf(60, 120, 180, 300),
                            selected = timeoutSecondsPerTurn,
                            suffix = stringResource(R.string.subagent_seconds),
                            customRange = ApiPreferences.MIN_SUBAGENT_TIMEOUT_SECONDS..ApiPreferences.MAX_SUBAGENT_TIMEOUT_SECONDS,
                            onSelect = { sec ->
                                scope.launch { apiPreferences.saveSubagentTimeoutSecondsPerTurn(sec) }
                            },
                        )
                    }
                }
            }

            item(key = "model_selection_header") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = surfaces.card,
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KiyoriUiShapes.control)
                                .clickable { onToggleModelSelection(!effectiveSwitchOn) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = KiyoriSubagentIcons.SubagentSquad,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "允许子智能体自主选模型",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = if (effectiveSwitchOn) {
                                        "已允许从下方勾选的 $selectedAvailableCount 个可用模型中按需路由，未指定时默认继承主对话模型"
                                    } else {
                                        "关闭时所有子智能体固定继承父对话当前模型"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            com.kiyori.ui.components.KiyoriSwitch(
                                checked = effectiveSwitchOn,
                                onCheckedChange = { next -> onToggleModelSelection(next) },
                            )
                        }

                        val hintText = inlineNote ?: when {
                            pendingEnable && selectedAvailableCount == 0 ->
                                "请先在下方至少勾选 1 个当前可用的模型，勾选后自动生效。"
                            modelSelectionEnabled && selectedAvailableCount == 0 ->
                                "当前白名单中没有可用模型，请补充勾选或关闭模型选择。"
                            else -> null
                        }
                        AnimatedVisibility(visible = hintText != null) {
                            if (hintText != null) {
                                val tone = if (inlineNote != null) KiyoriSemanticTone.ORANGE else KiyoriSemanticTone.BLUE
                                val colors = tone.resolveColors()
                                Surface(
                                    shape = KiyoriUiShapes.control,
                                    color = colors.container.copy(alpha = 0.85f),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ErrorOutline,
                                            contentDescription = null,
                                            tint = colors.icon,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = hintText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (effectiveSwitchOn) {
                if (candidateGroups.isEmpty()) {
                    item(key = "no_models") {
                        Surface(
                            shape = KiyoriUiShapes.card,
                            color = surfaces.card,
                        ) {
                            Text(
                                text = "当前尚未接入可用模型，请先在「模型配置」中添加模型后再配置白名单。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                            )
                        }
                    }
                } else {
                    candidateGroups.forEach { group ->
                        item(key = "group_${group.key}") {
                            Surface(
                                shape = KiyoriUiShapes.card,
                                color = surfaces.card,
                                border = BorderStroke(
                                    0.8.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                ),
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = group.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp),
                                    )
                                    group.rows.forEachIndexed { idx, row ->
                                        if (idx > 0) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(horizontal = 14.dp),
                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                            )
                                        }
                                        val isSelected = row.route.routeKey in allowedKeys
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .toggleable(
                                                    value = isSelected,
                                                    role = Role.Checkbox,
                                                ) { nextSelected ->
                                                    scope.launch {
                                                        val result = apiPreferences.setSubagentModelRouteSelected(
                                                            route = row.route,
                                                            selected = nextSelected,
                                                            validRouteKeys = availableRouteKeys,
                                                            enableAfterSelect = pendingEnable && !modelSelectionEnabled,
                                                        )
                                                        when (result) {
                                                            SubagentModelSelectionResult.APPLIED -> {
                                                                inlineNote = null
                                                                if (pendingEnable && nextSelected && row.available) {
                                                                    pendingEnable = false
                                                                }
                                                            }
                                                            SubagentModelSelectionResult.UNCHANGED -> {
                                                                if (pendingEnable && nextSelected && row.available) {
                                                                    pendingEnable = false
                                                                }
                                                            }
                                                            SubagentModelSelectionResult.REJECTED_LAST_AVAILABLE ->
                                                                inlineNote = "开启模型选择时至少保留 1 个可用模型；如需停用请关闭上方开关。"
                                                            SubagentModelSelectionResult.REJECTED_NO_AVAILABLE ->
                                                                inlineNote = "当前没有可用模型，无法开启模型选择。"
                                                            SubagentModelSelectionResult.REJECTED_UNAVAILABLE ->
                                                                inlineNote = "该模型配置已不可用，不能加入子智能体白名单。"
                                                        }
                                                    }
                                                }
                                                .padding(horizontal = 14.dp, vertical = 11.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = row.modelName,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = if (row.available) row.providerName else "原配置已移除（点击可清理）",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (row.available) {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    } else {
                                                        MaterialTheme.colorScheme.error
                                                    },
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Icon(
                                                imageVector = if (isSelected) {
                                                    Icons.Outlined.CheckCircle
                                                } else {
                                                    Icons.Outlined.RadioButtonUnchecked
                                                },
                                                contentDescription = null,
                                                tint = if (isSelected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                                },
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        KiyoriLazyListScrollHandle(
            listState = listState,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
internal fun SegmentedIntSelector(
    title: String,
    subtitle: String,
    options: List<Int>,
    selected: Int,
    suffix: String,
    customRange: IntRange,
    onSelect: (Int) -> Unit,
) {
    val isCustomActive = selected !in options
    val initialText = if (selected in customRange) selected.toString() else ""
    var editorExpanded by rememberSaveable { mutableStateOf(false) }
    var draftText by rememberSaveable(selected) { mutableStateOf(initialText) }
    val parsedDraft = draftText.takeIf { it.all(Char::isDigit) }?.toIntOrNull()?.takeIf { it in customRange }
    val showRangeError = draftText.isNotEmpty() && parsedDraft == null

    fun applyDraft() {
        val value = parsedDraft ?: return
        onSelect(value)
        editorExpanded = false
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // 宽度不足时整项换行，保留自定义数值、单位和不同语言的完整标签。
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            (options + listOf<Int?>(null)).forEach { value ->
                val custom = value == null
                val highlighted = if (custom) isCustomActive || editorExpanded else value == selected && !editorExpanded
                val label = when {
                    value != null -> "$value$suffix"
                    !isCustomActive -> stringResource(R.string.subagent_custom)
                    selected == 0 -> "∞"
                    else -> "$selected$suffix"
                }
                Surface(
                    selected = highlighted,
                    onClick = {
                        if (value == null) {
                            draftText = initialText
                            editorExpanded = !editorExpanded
                        } else {
                            editorExpanded = false
                            onSelect(value)
                        }
                    },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    shape = KiyoriUiShapes.control,
                    color = if (highlighted) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
                    contentColor = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    border = if (highlighted) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)) else null,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (custom) Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = if (isCustomActive) stringResource(R.string.subagent_custom) else null,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = editorExpanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Surface(
                shape = KiyoriUiShapes.control,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        KiyoriOutlinedTextField(
                            value = draftText,
                            onValueChange = { draftText = it },
                            label = { Text(title) },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            isError = showRangeError,
                            placeholder = {
                                Text(
                                    text = stringResource(
                                        R.string.subagent_custom_range_hint,
                                        customRange.first,
                                        customRange.last,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            },
                            suffix = suffix.takeIf { it.isNotEmpty() }?.let { unit ->
                                {
                                    Text(
                                        text = unit,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            textStyle = MaterialTheme.typography.bodyMedium,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(onDone = { applyDraft() }),
                        )
                        FilledTonalButton(
                            onClick = { applyDraft() },
                            enabled = parsedDraft != null,
                            shape = KiyoriUiShapes.control,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.subagent_custom_apply),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    Text(
                        text = if (showRangeError) {
                            stringResource(
                                R.string.subagent_custom_range_error,
                                customRange.first,
                                customRange.last,
                            )
                        } else {
                            stringResource(
                                R.string.subagent_custom_range_hint,
                                customRange.first,
                                customRange.last,
                            ) + if (suffix.isNotEmpty()) " ($suffix)" else ""
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (showRangeError) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}

private fun buildCandidateGroups(
    configs: List<ModelConfigData>,
    saved: List<SubagentModelRoute>,
): List<ModelCandidateGroup> {
    val remainingSaved = saved.associateBy { it.routeKey }.toMutableMap()
    val groups = mutableListOf<ModelCandidateGroup>()
    for (config in configs) {
        val models = config.modelName.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (models.isEmpty()) continue
        val rows = models.mapIndexed { index, modelName ->
            val route = SubagentModelRoute(configId = config.id, modelIndex = index)
            remainingSaved.remove(route.routeKey)
            ModelCandidateRow(
                route = route,
                modelName = modelName,
                configName = config.name,
                providerName = config.apiProviderType.name,
                available = true,
            )
        }
        groups += ModelCandidateGroup(
            key = "config:${config.id}",
            title = config.name.ifBlank { config.id },
            rows = rows,
        )
    }
    if (remainingSaved.isNotEmpty()) {
        groups += ModelCandidateGroup(
            key = "unavailable",
            title = "已保存但当前不可用",
            rows = remainingSaved.values.map { route ->
                ModelCandidateRow(
                    route = route,
                    modelName = route.routeKey,
                    configName = route.configId,
                    providerName = "",
                    available = false,
                )
            },
        )
    }
    return groups
}
