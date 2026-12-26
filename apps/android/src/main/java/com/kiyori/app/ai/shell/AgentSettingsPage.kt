package com.kiyori.app.ai.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.AIForegroundService
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.ai.assistance.operit.data.preferences.WakeWordPreferences
import com.kiyori.ui.components.settings.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.ui.components.settings.LocalOpenKiyoriGlobalSettingsSearch
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsDetail
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.permissions.PermissionLevel
import com.kiyori.feature.permissions.ToolPermissionSystem
import com.kiyori.ui.components.settings.workspace.AssistantSearch
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage

/**
 * 智能体设置主枢纽页（对齐 DSH Go 4 组 21 行设计）：
 * - 移除顶部冗余的“当前对话模型”卡片，直接展示搜索胶囊与 4 张分组卡片（AI / 能力 / 对话外观 / 通用）；
 * - 全部 21 行为导航语义，避免滑动误触后台或权限副作用；
 * - 仅按需收集轻量只读 Flow 渲染有判断价值的右侧状态摘要，未加载前不展示虚假 0/关闭值；
 * - 局部搜索复用统一静态目录并直接分发字段级定位目标。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AgentSettingsPage(
    onOpenDetail: (KiyoriSettingsDetail, KiyoriSettingsAnchor?) -> Unit,
    onOpenGlobalAppearance: () -> Unit,
    initialAnchor: KiyoriSettingsAnchor? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val openGlobalSearch = LocalOpenKiyoriGlobalSettingsSearch.current
    val colors = LocalKiyoriSettingsColors.current
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current

    val modelConfigManager = remember(context) { ModelConfigManager(context.applicationContext) }
    val toolPermissionSystem = remember(context) { ToolPermissionSystem.getInstance(context.applicationContext) }
    val displayPrefs = remember(context) { DisplayPreferencesManager.getInstance(context.applicationContext) }
    val userPrefs = remember(context) { UserPreferencesManager.getInstance(context.applicationContext) }
    val apiPrefs = remember(context) { ApiPreferences.getInstance(context.applicationContext) }
    val wakePrefs = remember(context) { WakeWordPreferences(context.applicationContext) }

    val modelConfigIds by modelConfigManager.configListFlow
        .collectAsStateWithLifecycle<List<String>?>(initialValue = null)
    val masterPermission by toolPermissionSystem.masterSwitchFlow
        .collectAsStateWithLifecycle<PermissionLevel?>(initialValue = null)
    val screenControlEnabled by displayPrefs.enableScreenControlPlugin
        .collectAsStateWithLifecycle<Boolean?>(initialValue = null)
    val subagentConcurrent by apiPrefs.subagentMaxConcurrentFlow
        .collectAsStateWithLifecycle<Int?>(initialValue = null)
    val memoryAutoUpdate by apiPrefs.enableMemoryAutoUpdateFlow
        .collectAsStateWithLifecycle<Boolean?>(initialValue = null)
    val chatStyle by userPrefs.chatStyle
        .collectAsStateWithLifecycle<String?>(initialValue = null)
    val useBackgroundImage by userPrefs.useBackgroundImage
        .collectAsStateWithLifecycle<Boolean?>(initialValue = null)
    val backgroundMediaType by userPrefs.backgroundMediaType
        .collectAsStateWithLifecycle<String?>(initialValue = null)
    val enterToSend by displayPrefs.enableEnterToSend
        .collectAsStateWithLifecycle<Boolean?>(initialValue = null)
    val wakeListening by wakePrefs.alwaysListeningEnabledFlow
        .collectAsStateWithLifecycle<Boolean?>(initialValue = null)
    val keepAliveEnabled by displayPrefs.enableBackgroundKeepAlive
        .collectAsStateWithLifecycle<Boolean?>(initialValue = null)
    val externalHttpState by AIForegroundService.externalHttpState.collectAsState()

    var searchActive by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var anchorConsumed by rememberSaveable(initialAnchor) { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val catalog = remember(resources, configuration) {
        assistantSettingsCatalog { resources.getString(it) }
    }
    val matches = remember(query, catalog) {
        assistantSearchResults(catalog, query)
    }

    LaunchedEffect(initialAnchor, anchorConsumed) {
        if (!anchorConsumed && initialAnchor == KiyoriSettingsAnchor.AGENT_APPEARANCE_GROUP) {
            anchorConsumed = true
            // 索引 0 = search，1 = AI，2 = Capabilities，3 = Chat Appearance
            listState.animateScrollToItem(3)
        }
    }

    BackHandler(enabled = searchActive) {
        if (query.isNotEmpty()) {
            query = ""
        } else {
            searchActive = false
        }
    }

    val modelsSummary = modelConfigIds?.let { ids ->
        val uniqueCount = ids.distinct().size
        if (uniqueCount == 0) {
            stringResource(R.string.agent_summary_not_configured)
        } else {
            stringResource(R.string.agent_summary_configs_count, uniqueCount)
        }
    }
    val permissionSummary: Pair<String, KiyoriSemanticTone?>? = when (masterPermission) {
        null -> null
        PermissionLevel.ASK -> stringResource(R.string.agent_summary_perm_ask) to null
        PermissionLevel.ALLOW -> stringResource(R.string.agent_summary_perm_allow) to KiyoriSemanticTone.ORANGE
        PermissionLevel.FORBID -> stringResource(R.string.agent_summary_perm_forbid) to null
    }
    val screenSummary = if (screenControlEnabled == false) {
        stringResource(R.string.agent_summary_off)
    } else {
        null
    }
    val subagentSummary = subagentConcurrent?.let {
        stringResource(R.string.agent_summary_subagent_concurrent, it)
    }
    val memorySummary = memoryAutoUpdate?.let { auto ->
        stringResource(if (auto) R.string.agent_summary_memory_auto else R.string.agent_summary_memory_manual)
    }
    val chatStyleSummary = chatStyle?.let { style ->
        stringResource(
            if (style == UserPreferencesManager.CHAT_STYLE_BUBBLE) {
                R.string.kiyori_appearance_summary_bubble
            } else {
                R.string.kiyori_appearance_summary_classic
            },
        )
    }
    val backgroundSummary = if (useBackgroundImage == true) {
        stringResource(
            if (backgroundMediaType == UserPreferencesManager.MEDIA_TYPE_VIDEO) {
                R.string.agent_summary_bg_video
            } else {
                R.string.agent_summary_bg_image
            },
        )
    } else {
        null
    }
    val interactionSummary = if (enterToSend == true) {
        stringResource(R.string.agent_summary_enter_to_send)
    } else {
        null
    }
    val voiceSummary = if (wakeListening == true) {
        stringResource(R.string.agent_summary_wake_enabled)
    } else {
        null
    }
    val notifyBgSummary = if (keepAliveEnabled == true) {
        stringResource(R.string.agent_summary_keep_alive_on)
    } else {
        null
    }
    val lanSummary: Pair<String, KiyoriSemanticTone?>? = when {
        externalHttpState.isRunning -> stringResource(R.string.agent_summary_http_running) to null
        !externalHttpState.lastError.isNullOrBlank() -> stringResource(R.string.agent_summary_http_failed) to KiyoriSemanticTone.RED
        else -> null
    }

    KiyoriSpotFocusScope(targetAnchor = initialAnchor) {
    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.agent_settings_title),
        onBack = {
            if (searchActive) {
                query = ""
                searchActive = false
            } else {
                navigation.onClick()
            }
        },
        navigationIcon = navigation.icon,
        listState = listState,
        modifier = modifier,
    ) {
        item(key = "agent_search_bar") {
            Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 12.dp)) {
                if (!searchActive) {
                    KiyoriHubSearchCapsule(
                        placeholder = stringResource(R.string.agent_settings_search_hint),
                        onClick = { searchActive = true },
                    )
                } else {
                    AssistantSearch(
                        query = query,
                        placeholder = stringResource(R.string.agent_settings_search_hint),
                        onChange = { query = it },
                    )
                }
            }
        }

        if (searchActive && query.isBlank()) {
            item(key = "agent_search_quick_entries") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.agent_settings_search_quick_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.secondaryText,
                    )
                    val quickIds = listOf("models", "screen", "background", "env")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        quickIds.mapNotNull { id -> allAgentSettingsRows.firstOrNull { it.id == id } }.forEach { row ->
                            AssistChip(
                                onClick = { onOpenDetail(row.detail, row.anchor) },
                                label = { Text(stringResource(row.titleRes)) },
                            )
                        }
                    }
                }
            }
        } else if (searchActive && query.isNotBlank()) {
            if (matches.isEmpty()) {
                item(key = "agent_search_empty") {
                    KiyoriStateMessage(
                        title = stringResource(R.string.agent_settings_search_empty_title),
                        description = stringResource(R.string.agent_settings_search_empty_desc),
                        icon = Icons.Outlined.Search,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        action = {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { openGlobalSearch(query) }) {
                                    Text(stringResource(R.string.agent_settings_search_global_action))
                                }
                                TextButton(onClick = { query = "" }) {
                                    Text(stringResource(R.string.clear))
                                }
                            }
                        },
                    )
                }
            } else {
                item(key = "agent_search_results") {
                    KiyoriHubSettingsSection {
                        matches.forEachIndexed { index, entry ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(role = Role.Button) {
                                        val target = entry.target
                                        if (target is KiyoriSettingsSearchTarget.Detail) {
                                            onOpenDetail(target.detail, target.anchor)
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = entry.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.primaryText,
                                )
                                Text(
                                    text = entry.path,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText,
                                )
                            }
                            if (index != matches.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = colors.divider,
                                    thickness = 0.6.dp,
                                )
                            }
                        }
                    }
                }
            }
        } else {
            items(
                items = agentSettingsGroups,
                key = { it.id.name },
            ) { group ->
                val groupTone = group.id.tone
                val sectionModifier = if (group.id == AgentSettingsGroupId.CHAT_APPEARANCE) {
                    Modifier.kiyoriSpotAnchor(
                        anchor = KiyoriSettingsAnchor.AGENT_APPEARANCE_GROUP,
                        cornerRadius = 20.dp,
                    )
                } else {
                    Modifier
                }
                KiyoriHubSettingsSection(
                    title = stringResource(group.id.titleRes),
                    modifier = sectionModifier,
                ) {
                    group.entries.forEachIndexed { index, row ->
                        val (valueText, valueTone) = when (row.id) {
                            "models" -> modelsSummary to null
                            "tools" -> (permissionSummary?.first to permissionSummary?.second)
                            "screen" -> screenSummary to null
                            "delegation" -> subagentSummary to null
                            "memory" -> memorySummary to null
                            "style" -> chatStyleSummary to null
                            "background" -> backgroundSummary to null
                            "input" -> interactionSummary to null
                            "voice" -> voiceSummary to null
                            "backgroundWork" -> notifyBgSummary to null
                            "lan" -> (lanSummary?.first to lanSummary?.second)
                            else -> null to null
                        }
                        KiyoriHubSettingsRow(
                            title = stringResource(row.titleRes),
                            icon = row.icon,
                            iconTone = groupTone,
                            tinted = true,
                            value = valueText,
                            valueTone = valueTone,
                            onClick = { onOpenDetail(row.detail, row.anchor) },
                        )
                        if (index != group.entries.lastIndex) {
                            KiyoriHubRowDivider(hasLeadingIcon = true)
                        }
                    }
                    if (group.id == AgentSettingsGroupId.CHAT_APPEARANCE) {
                        KiyoriHubRowDivider(hasLeadingIcon = true)
                        KiyoriHubSettingsRow(
                            title = stringResource(R.string.appearance_row_global_appearance_link),
                            subtitle = stringResource(R.string.appearance_row_global_appearance_link_desc),
                            icon = Icons.Outlined.Palette,
                            iconTone = groupTone,
                            tinted = false,
                            onClick = onOpenGlobalAppearance,
                        )
                    }
                }
            }
            item(key = "agent_bottom_spacer") {
                Spacer(Modifier.height(12.dp))
            }
        }
    }
    }
}
