package com.kiyori.feature.chat.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import com.kiyori.data.agent.SubagentModelRoute
import com.kiyori.data.agent.SubagentModelSelectionResult
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.design.theme.KiyoriSemanticTone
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
            title = "子智能体设置",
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
                        inlineNote = "当前没有可用模型，无法开启模型选择。"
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
                                text = "运行限制",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        SegmentedIntSelector(
                            title = "最大委派深度",
                            subtitle = "限制子智能体继续向下派发子智能体的最大层数（默认 2 层）",
                            options = (ApiPreferences.MIN_SUBAGENT_MAX_DEPTH..ApiPreferences.MAX_SUBAGENT_MAX_DEPTH).toList(),
                            selected = maxDepth,
                            suffix = "层",
                            onSelect = { depth ->
                                scope.launch { apiPreferences.saveSubagentMaxDepth(depth) }
                            },
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                        SegmentedIntSelector(
                            title = "最大并发数",
                            subtitle = "同一时间允许并行运行的子智能体数量上限，超出自动排队（默认 3 个）",
                            options = (ApiPreferences.MIN_SUBAGENT_MAX_CONCURRENT..ApiPreferences.MAX_SUBAGENT_MAX_CONCURRENT).toList(),
                            selected = maxConcurrent,
                            suffix = "个",
                            onSelect = { limit ->
                                scope.launch { apiPreferences.saveSubagentMaxConcurrent(limit) }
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
                                imageVector = Icons.Outlined.AccountTree,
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
                            Switch(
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
private fun SegmentedIntSelector(
    title: String,
    subtitle: String,
    options: List<Int>,
    selected: Int,
    suffix: String,
    onSelect: (Int) -> Unit,
) {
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { value ->
                val isSelected = value == selected
                Surface(
                    onClick = { onSelect(value) },
                    modifier = Modifier.weight(1f).height(34.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)
                    },
                    border = if (isSelected) {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
                    } else null,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "$value$suffix",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                        )
                    }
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
