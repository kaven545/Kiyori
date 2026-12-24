package com.kiyori.app.ai.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.model.getModelList
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Kiyori 内置智能体详情页（对齐定稿 §4.1）：
 * - 模型与分配：对话模型（校验 FunctionType.CHAT 绑定与索引有效性）、模型与服务商、功能模型分配；
 * - 上下文与总结：上下文窗口与自动总结、历史媒体保留（直达对应分区）；
 * - 执行限制：每轮模型请求上限（严格沿用 ApiPreferences.CHAT_REQUEST_LIMITS = 32/64/128/256）；
 * - 历史授权：仅存在旧套餐授权时展示。
 */
@Composable
internal fun KiyoriRuntimePage(
    onOpenModelConfig: () -> Unit,
    onOpenFunctionalConfig: (FunctionType?) -> Unit,
    onOpenContextSummary: (Int) -> Unit,
    onOpenChatGptAccount: () -> Unit = {},
    initialAnchor: KiyoriSettingsAnchor? = null,
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val context = LocalContext.current
    val colors = LocalKiyoriSettingsColors.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val functionalConfigManager = remember(context) { FunctionalConfigManager(context.applicationContext) }
    val modelConfigManager = remember(context) { ModelConfigManager(context.applicationContext) }
    val apiPreferences = remember(context) { ApiPreferences.getInstance(context.applicationContext) }

    val chatGptOverview by directory.chatGpt.collectAsStateWithLifecycle()
    val hasPlan = chatGptOverview.registrations.any { it.hasInferenceGrant }

    val assignments by functionalConfigManager.functionConfigMappingWithIndexFlow
        .collectAsStateWithLifecycle<Map<FunctionType, FunctionConfigMapping>?>(initialValue = null)
    val chatMapping = assignments?.get(FunctionType.CHAT) ?: FunctionConfigMapping()
    val chatLoadState by remember(chatMapping.configId) {
        modelConfigManager.getModelConfigLoadStateFlow(chatMapping.configId)
    }.collectAsStateWithLifecycle(initialValue = null)

    val chatModelStatus: Pair<String?, KiyoriSemanticTone?> = remember(assignments, chatMapping, chatLoadState) {
        if (assignments == null || chatLoadState == null) return@remember null to null
        when (val state = chatLoadState) {
            is ModelConfigManager.ModelConfigLoadState.Ready -> {
                val models = getModelList(state.config.modelName)
                val exact = models.getOrNull(chatMapping.modelIndex)?.takeIf(String::isNotBlank)
                if (exact != null) {
                    exact to null
                } else {
                    "需重新分配" to KiyoriSemanticTone.ORANGE
                }
            }
            is ModelConfigManager.ModelConfigLoadState.Corrupted ->
                "需重新分配" to KiyoriSemanticTone.RED
            else -> "未配置" to KiyoriSemanticTone.ORANGE
        }
    }

    val requestLimit by apiPreferences.chatRequestLimitFlow.collectAsState(initial = null)
    var savingLimit by remember { mutableStateOf(false) }
    val saveErrorText = stringResource(R.string.model_config_error_save_failed)

    var highlightLimit by remember { mutableStateOf(false) }
    var anchorConsumed by rememberSaveable(initialAnchor) { mutableStateOf(false) }
    LaunchedEffect(initialAnchor, anchorConsumed) {
        if (!anchorConsumed && initialAnchor == KiyoriSettingsAnchor.KIYORI_REQUEST_LIMIT) {
            anchorConsumed = true
            listState.animateScrollToItem(2)
            highlightLimit = true
            delay(1200)
            highlightLimit = false
        }
    }

    KiyoriCollapsingSettingsPage(
        title = "Kiyori",
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        snackbarHostState = snackbarHostState,
        listState = listState,
        modifier = modifier,
    ) {
        item(key = "kiyori_models") {
            KiyoriHubSettingsSection(
                title = "模型与分配",
            ) {
                KiyoriHubSettingsRow(
                    title = "对话模型",
                    icon = Icons.Outlined.AutoAwesome,
                    tinted = false,
                    value = chatModelStatus.first,
                    valueTone = chatModelStatus.second,
                    onClick = { onOpenFunctionalConfig(FunctionType.CHAT) },
                )
                KiyoriHubRowDivider(hasLeadingIcon = true)
                KiyoriHubSettingsRow(
                    title = stringResource(R.string.agent_row_models),
                    icon = Icons.Outlined.Settings,
                    tinted = false,
                    onClick = onOpenModelConfig,
                )
                KiyoriHubRowDivider(hasLeadingIcon = true)
                KiyoriHubSettingsRow(
                    title = stringResource(R.string.kiyori_ai_settings_function_models),
                    icon = Icons.Outlined.Tune,
                    tinted = false,
                    onClick = { onOpenFunctionalConfig(null) },
                )
            }
        }

        item(key = "kiyori_context") {
            KiyoriHubSettingsSection(
                title = "上下文与总结",
            ) {
                KiyoriHubSettingsRow(
                    title = "上下文窗口与自动总结",
                    icon = Icons.Outlined.History,
                    tinted = false,
                    onClick = { onOpenContextSummary(0) },
                )
                KiyoriHubRowDivider(hasLeadingIcon = true)
                KiyoriHubSettingsRow(
                    title = "历史媒体保留",
                    icon = Icons.Outlined.PermMedia,
                    tinted = false,
                    onClick = { onOpenContextSummary(2) },
                )
            }
        }

        item(key = "kiyori_limits") {
            val mistColors = kiyoriMistBackdropColors()
            KiyoriHubSettingsSection(
                title = "执行限制",
                footer = stringResource(R.string.kiyori_request_limit_note),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (highlightLimit) colors.accent.copy(alpha = 0.08f) else androidx.compose.ui.graphics.Color.Transparent,
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.kiyori_request_limit_title),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Normal,
                            color = colors.primaryText,
                        )
                        requestLimit?.let { current ->
                            Text(
                                text = stringResource(R.string.kiyori_request_limit_times, current),
                                style = KiyoriTextStyles.tabular(MaterialTheme.typography.bodyMedium),
                                color = colors.secondaryText,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(KiyoriUiShapes.pill)
                            .background(mistColors.sunkenFill)
                            .padding(3.dp)
                            .selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ApiPreferences.CHAT_REQUEST_LIMITS.forEach { limit ->
                            val selected = requestLimit == limit
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(KiyoriUiShapes.pill)
                                    .background(
                                        if (selected) colors.cardBackground else androidx.compose.ui.graphics.Color.Transparent,
                                    )
                                    .selectable(
                                        selected = selected,
                                        enabled = requestLimit != null && !savingLimit,
                                        role = Role.RadioButton,
                                    ) {
                                        if (selected || savingLimit) return@selectable
                                        savingLimit = true
                                        scope.launch {
                                            try {
                                                apiPreferences.saveChatRequestLimit(limit)
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (error: Exception) {
                                                AppLogger.e("KiyoriRuntimePage", "Cannot save chat request limit", error)
                                                snackbarHostState.showSnackbar(saveErrorText)
                                            } finally {
                                                savingLimit = false
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = limit.toString(),
                                    style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelLarge),
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) colors.primaryText else colors.secondaryText,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (hasPlan) {
            item(key = "kiyori_legacy_plan") {
                KiyoriHubSettingsSection(
                    title = "历史授权",
                    footer = "旧套餐仅用于继续原有对话。新的 Codex 对话需在「我的账号」中单独授权。",
                ) {
                    KiyoriHubSettingsRow(
                        title = "管理历史授权",
                        icon = Icons.Outlined.VerifiedUser,
                        tinted = false,
                        onClick = onOpenChatGptAccount,
                    )
                }
            }
        }

        item(key = "kiyori_bottom_spacer") {
            Spacer(Modifier.height(12.dp))
        }
    }
}
