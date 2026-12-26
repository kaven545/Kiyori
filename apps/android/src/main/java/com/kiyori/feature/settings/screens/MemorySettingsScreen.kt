package com.kiyori.feature.settings.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.CloudEmbeddingConfig
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.ai.assistance.operit.data.model.MemoryScoreMode
import com.ai.assistance.operit.data.model.MemorySearchConfig
import com.ai.assistance.operit.data.model.MemorySearchPreset
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.ui.components.settings.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.ui.components.settings.hub.KiyoriHubRowDivider
import com.kiyori.ui.components.settings.hub.KiyoriHubSettingsRow
import com.kiyori.ui.components.settings.hub.KiyoriHubSettingsSection
import com.kiyori.ui.components.settings.hub.KiyoriHubSwitchRow
import com.kiyori.ui.components.settings.KiyoriSpotFocusScope
import com.kiyori.ui.components.settings.kiyoriSpotAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.data.preferences.MemorySearchSettingsPreferences
import com.kiyori.data.preferences.preferencesManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.knowledge.viewmodel.MemoryViewModel
import com.kiyori.feature.knowledge.viewmodel.MemoryViewModelFactory
import com.kiyori.ui.components.settings.workspace.AssistantInlineBanner
import com.kiyori.ui.components.settings.workspace.AssistantSections
import com.kiyori.ui.components.settings.workspace.KiyoriSettingsChoiceChipsRow
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.KiyoriSettingsSliderRow
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 记忆独立设置页（对齐定稿 §4.3）：
 * - 顶行提供“打开记忆库”直达入口并展示当前记忆空间归属，空间未就绪前不写临时 default；
 * - 自动记忆更新为独立即时开关（ApiPreferences），提取规则/检索权重/云端嵌入属于按空间隔离的显式保存表单；
 * - API Key 显隐不入 rememberSaveable，并在 ON_PAUSE、切分区与离场时强制重遮罩。
 */
@Composable
internal fun MemorySettingsScreen(
    onOpenMemoryLibrary: () -> Unit,
    initialAnchor: KiyoriSettingsAnchor? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = LocalKiyoriSettingsColors.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val activeSpaceId by preferencesManager.activeMemorySpaceIdFlow.collectAsState(initial = null)
    val apiPreferences = remember(context) { ApiPreferences.getInstance(context.applicationContext) }
    val automaticEnabled by apiPreferences.enableMemoryAutoUpdateFlow.collectAsState(initial = null)

    var automaticSaving by remember { mutableStateOf(false) }
    val failedMsg = stringResource(R.string.kiyori_settings_operation_failed)

    val resolvedSpaceId = activeSpaceId
    if (resolvedSpaceId == null) {
        KiyoriCollapsingSettingsPage(
            title = stringResource(R.string.agent_row_memory),
            onBack = navigation.onClick,
            navigationIcon = navigation.icon,
            modifier = modifier,
        ) {
            item(key = "memory_loading") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator()
                }
            }
        }
        return
    }

    val viewModel: MemoryViewModel = viewModel(
        key = "settings:$resolvedSpaceId",
        factory = MemoryViewModelFactory(context.applicationContext, resolvedSpaceId),
    )
    val uiState by viewModel.uiState.collectAsState()

    val listState = rememberLazyListState()
    var section by rememberSaveable {
        mutableIntStateOf(if (initialAnchor == KiyoriSettingsAnchor.MEMORY_CLOUD_EMBEDDING) 2 else 0)
    }
    var anchorScrolled by rememberSaveable(initialAnchor) { mutableStateOf(false) }
    LaunchedEffect(initialAnchor, anchorScrolled, uiState.error) {
        if (!anchorScrolled && initialAnchor == KiyoriSettingsAnchor.MEMORY_CLOUD_EMBEDDING) {
            anchorScrolled = true
            section = 2
            val targetIndex = if (uiState.error.isNullOrBlank()) 2 else 3
            listState.animateScrollToItem(targetIndex)
        }
    }

    val currentConfig = uiState.searchConfig
    val cloudConfig = uiState.cloudEmbeddingConfig

    var keywordWeight by remember(resolvedSpaceId, currentConfig) { mutableFloatStateOf(currentConfig.keywordWeight) }
    var tagWeight by remember(resolvedSpaceId, currentConfig) { mutableFloatStateOf(currentConfig.tagWeight) }
    var vectorWeight by remember(resolvedSpaceId, currentConfig) { mutableFloatStateOf(currentConfig.vectorWeight) }
    var edgeWeight by remember(resolvedSpaceId, currentConfig) { mutableFloatStateOf(currentConfig.edgeWeight) }
    var cognitiveWeight by remember(resolvedSpaceId, currentConfig) { mutableFloatStateOf(currentConfig.cognitiveWeight) }
    var decayHalfLifeDays by remember(resolvedSpaceId, currentConfig) { mutableFloatStateOf(currentConfig.decayHalfLifeDays.toFloat()) }
    var prioritizePinned by remember(resolvedSpaceId, currentConfig) { mutableStateOf(currentConfig.prioritizePinned) }
    var scoreMode by remember(resolvedSpaceId, currentConfig) { mutableStateOf(currentConfig.scoreMode) }

    var autoSaveMinutes by remember(resolvedSpaceId, uiState.autoSaveIntervalMinutes) {
        mutableFloatStateOf(uiState.autoSaveIntervalMinutes.toFloat())
    }
    var customRules by remember(resolvedSpaceId, uiState.memoryExtractionCustomRules) {
        mutableStateOf(uiState.memoryExtractionCustomRules)
    }
    var reviewMode by remember(resolvedSpaceId, uiState.autoExtractReviewMode) {
        mutableStateOf(uiState.autoExtractReviewMode)
    }
    var startupKind by remember(resolvedSpaceId, uiState.defaultStartupKind) {
        mutableStateOf(uiState.defaultStartupKind)
    }

    var cloudEnabled by remember(resolvedSpaceId, cloudConfig) { mutableStateOf(cloudConfig.enabled) }
    var endpoint by remember(resolvedSpaceId, cloudConfig) {
        mutableStateOf(cloudConfig.endpoint.filterNot(Char::isWhitespace))
    }
    var apiKey by remember(resolvedSpaceId, cloudConfig) { mutableStateOf(cloudConfig.apiKey) }
    var model by remember(resolvedSpaceId, cloudConfig) { mutableStateOf(cloudConfig.model) }
    var showApiKey by remember(resolvedSpaceId) { mutableStateOf(false) }

    // 暂停、切换分区与离场立即重遮罩 API Key，不保留明文可见态。
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) showApiKey = false
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            showApiKey = false
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    LaunchedEffect(section) {
        showApiKey = false
        if (section == 2) {
            viewModel.refreshEmbeddingDimensionUsage()
        }
    }
    LaunchedEffect(uiState.message) {
        val msg = uiState.message
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
        }
    }

    val editedCloud = CloudEmbeddingConfig(
        enabled = cloudEnabled,
        endpoint = endpoint.trim(),
        apiKey = apiKey,
        model = model.trim(),
    ).normalized()
    val draftConfig = MemorySearchConfig(
        scoreMode = scoreMode,
        keywordWeight = keywordWeight,
        tagWeight = tagWeight,
        vectorWeight = vectorWeight,
        edgeWeight = edgeWeight,
        cognitiveWeight = cognitiveWeight,
        decayHalfLifeDays = decayHalfLifeDays.roundToInt(),
        prioritizePinned = prioritizePinned,
    ).normalized()

    val cloudUnchanged = editedCloud == cloudConfig.normalized()
    val dirty = draftConfig != currentConfig ||
        !cloudUnchanged ||
        autoSaveMinutes.roundToInt() != uiState.autoSaveIntervalMinutes ||
        customRules != uiState.memoryExtractionCustomRules ||
        reviewMode != uiState.autoExtractReviewMode ||
        startupKind != uiState.defaultStartupKind

    val cloudReady = editedCloud.isReady()
    val hasSource = draftConfig.hasCandidateSource(cloudReady)
    val missingVector = draftConfig.vectorWeight > 0f && !cloudReady
    val endpointValid = !cloudEnabled || (
        editedCloud.endpoint.startsWith("https://") || editedCloud.endpoint.startsWith("http://")
        )
    val canSave = dirty &&
        !uiState.isSaving &&
        !uiState.isEmbeddingRebuildRunning &&
        !automaticSaving &&
        hasSource &&
        !missingVector &&
        (!cloudEnabled || (cloudReady && endpointValid))

    var confirmDiscard by remember { mutableStateOf(false) }
    fun handleBack() {
        if (dirty && !uiState.isSaving) {
            confirmDiscard = true
        } else {
            navigation.onClick()
        }
    }
    BackHandler(enabled = dirty, onBack = ::handleBack)

    KiyoriSpotFocusScope(targetAnchor = initialAnchor) {
    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.agent_row_memory),
        onBack = ::handleBack,
        navigationIcon = navigation.icon,
        snackbarHostState = snackbarHostState,
        listState = listState,
        modifier = modifier,
    ) {
        item(key = "memory_hub_top") {
            KiyoriHubSettingsSection(
                title = "记忆空间 · $resolvedSpaceId",
                footer = "以下检索、提取与云端嵌入配置归属当前空间；自动记忆更新开关作用于全局。",
            ) {
                KiyoriHubSettingsRow(
                    title = "打开记忆库",
                    subtitle = "浏览、整理与编辑已保存的记忆条目",
                    icon = Icons.Outlined.Bookmarks,
                    tinted = false,
                    onClick = onOpenMemoryLibrary,
                )
                KiyoriHubRowDivider(hasLeadingIcon = true)
                KiyoriHubSwitchRow(
                    title = "自动更新记忆",
                    subtitle = "对话结束后按设定策略自动提炼并更新长期记忆",
                    checked = automaticEnabled == true,
                    enabled = automaticEnabled != null && !automaticSaving,
                    onCheckedChange = { next ->
                        if (automaticSaving) return@KiyoriHubSwitchRow
                        automaticSaving = true
                        scope.launch {
                            try {
                                apiPreferences.saveEnableMemoryAutoUpdate(next)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                snackbarHostState.showSnackbar(failedMsg)
                            } finally {
                                automaticSaving = false
                            }
                        }
                    },
                )
            }
        }

        item(key = "memory_tabs") {
            AssistantSections(
                titles = listOf("自动提取", "检索与评分", "云端嵌入"),
                selected = section,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            ) { section = it }
        }

        if (!uiState.error.isNullOrBlank()) {
            item(key = "memory_error") {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    AssistantInlineBanner(
                        message = uiState.error.orEmpty(),
                        tone = KiyoriSemanticTone.RED,
                    )
                }
            }
        }

        when (section) {
            0 -> item(key = "memory_extract") {
                KiyoriHubSettingsSection(title = "提取与审核策略") {
                    KiyoriSettingsSliderRow(
                        title = "自动提取间隔",
                        value = autoSaveMinutes,
                        valueRange = 1f..120f,
                        valueLabel = "${autoSaveMinutes.roundToInt()} 分钟",
                        defaultValue = MemorySearchSettingsPreferences.DEFAULT_AUTO_SAVE_INTERVAL_MINUTES.toFloat(),
                        onValueChange = { autoSaveMinutes = it.roundToInt().toFloat() },
                        onValueChangeFinished = {},
                        onReset = { autoSaveMinutes = MemorySearchSettingsPreferences.DEFAULT_AUTO_SAVE_INTERVAL_MINUTES.toFloat() },
                    )
                    KiyoriHubRowDivider(hasLeadingIcon = false)
                    KiyoriSettingsChoiceChipsRow(
                        title = "自动提取审核方式",
                        options = listOf(
                            MemorySearchSettingsPreferences.REVIEW_MODE_REVIEW_FIRST to "先审后存",
                            MemorySearchSettingsPreferences.REVIEW_MODE_DIRECT_NEW_ONLY to "直接写入新记忆",
                        ),
                        selected = reviewMode,
                        onSelect = { reviewMode = it },
                    )
                    KiyoriHubRowDivider(hasLeadingIcon = false)
                    KiyoriSettingsChoiceChipsRow(
                        title = "记忆库默认视图",
                        options = listOf(
                            MemoryLibraryPolicy.ALL to "全部",
                            MemoryLibraryPolicy.MEMORY to "记忆",
                            MemoryLibraryPolicy.DIARY to "日记",
                            MemoryLibraryPolicy.KNOWLEDGE to "知识",
                        ),
                        selected = startupKind,
                        onSelect = { startupKind = it },
                    )
                    KiyoriHubRowDivider(hasLeadingIcon = false)
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                        KiyoriOutlinedTextField(
                            value = customRules,
                            onValueChange = { customRules = it },
                            label = { Text("自定义记忆提取规则") },
                            minLines = 3,
                            maxLines = 6,
                            modifier = Modifier.fillMaxWidth(),
                            colors = kiyoriSettingsOutlinedTextFieldColors(),
                        )
                    }
                }
            }

            1 -> item(key = "memory_search") {
                val matchedPreset = MemorySearchPreset.matching(draftConfig)
                KiyoriHubSettingsSection(
                    title = "检索权重与评分",
                    footer = if (!hasSource) {
                        "至少保留一项大于 0 的候选检索权重（关键词、标签或已就绪的云端向量）。"
                    } else if (missingVector) {
                        "向量权重大于 0，请先在「云端嵌入」中启用并填写完整配置。"
                    } else {
                        null
                    },
                ) {
                    KiyoriSettingsChoiceChipsRow(
                        title = "快速预设",
                        options = MemorySearchPreset.entries.map { preset ->
                            preset to when (preset) {
                                MemorySearchPreset.EVERYDAY -> "日常"
                                MemorySearchPreset.PRECISE -> "精准"
                                MemorySearchPreset.CONTINUITY -> "连续"
                                MemorySearchPreset.SEMANTIC -> "语义"
                            }
                        },
                        selected = matchedPreset ?: MemorySearchPreset.EVERYDAY,
                        onSelect = { preset ->
                            val c = preset.config
                            scoreMode = c.scoreMode
                            keywordWeight = c.keywordWeight
                            tagWeight = c.tagWeight
                            vectorWeight = c.vectorWeight
                            edgeWeight = c.edgeWeight
                            cognitiveWeight = c.cognitiveWeight
                            decayHalfLifeDays = c.decayHalfLifeDays.toFloat()
                            prioritizePinned = c.prioritizePinned
                        },
                    )
                    KiyoriHubRowDivider(hasLeadingIcon = false)
                    KiyoriSettingsChoiceChipsRow(
                        title = "评分模式",
                        options = listOf(
                            MemoryScoreMode.BALANCED to "综合评分",
                            MemoryScoreMode.KEYWORD_FIRST to "关键词优先",
                            MemoryScoreMode.SEMANTIC_FIRST to "语义优先",
                        ),
                        selected = scoreMode,
                        onSelect = { scoreMode = it },
                    )
                    KiyoriHubRowDivider(hasLeadingIcon = false)
                    KiyoriSettingsSliderRow(
                        title = "关键词权重",
                        value = keywordWeight,
                        valueRange = 0f..20f,
                        valueLabel = String.format(Locale.US, "%.1f", keywordWeight),
                        defaultValue = 10.0f,
                        onValueChange = { keywordWeight = it },
                        onValueChangeFinished = {},
                    )
                    KiyoriHubRowDivider(hasLeadingIcon = false)
                    KiyoriSettingsSliderRow(
                        title = "标签权重",
                        value = tagWeight,
                        valueRange = 0f..20f,
                        valueLabel = String.format(Locale.US, "%.1f", tagWeight),
                        defaultValue = 0.0f,
                        onValueChange = { tagWeight = it },
                        onValueChangeFinished = {},
                    )
                    KiyoriHubRowDivider(hasLeadingIcon = false)
                    KiyoriSettingsSliderRow(
                        title = "向量权重",
                        value = vectorWeight,
                        valueRange = 0f..2f,
                        valueLabel = String.format(Locale.US, "%.2f", vectorWeight),
                        defaultValue = 0.0f,
                        onValueChange = { vectorWeight = it },
                        onValueChangeFinished = {},
                    )
                    KiyoriHubRowDivider(hasLeadingIcon = false)
                    KiyoriSettingsSliderRow(
                        title = "图谱关系权重",
                        value = edgeWeight,
                        valueRange = 0f..2f,
                        valueLabel = String.format(Locale.US, "%.2f", edgeWeight),
                        defaultValue = 0.4f,
                        onValueChange = { edgeWeight = it },
                        onValueChangeFinished = {},
                    )
                    KiyoriHubRowDivider(hasLeadingIcon = false)
                    KiyoriSettingsSliderRow(
                        title = "认知重排权重",
                        value = cognitiveWeight,
                        valueRange = 0f..2f,
                        valueLabel = String.format(Locale.US, "%.2f", cognitiveWeight),
                        defaultValue = 0.25f,
                        onValueChange = { cognitiveWeight = it },
                        onValueChangeFinished = {},
                    )
                    KiyoriHubRowDivider(hasLeadingIcon = false)
                    KiyoriSettingsSliderRow(
                        title = "衰减半衰期",
                        value = decayHalfLifeDays,
                        valueRange = 7f..365f,
                        valueLabel = "${decayHalfLifeDays.roundToInt()} 天",
                        defaultValue = 30f,
                        onValueChange = { decayHalfLifeDays = it.roundToInt().toFloat() },
                        onValueChangeFinished = {},
                    )
                    KiyoriHubRowDivider(hasLeadingIcon = false)
                    KiyoriHubSwitchRow(
                        title = "置顶记忆优先",
                        checked = prioritizePinned,
                        onCheckedChange = { prioritizePinned = it },
                    )
                }
            }

            2 -> item(key = "memory_cloud") {
                KiyoriHubSettingsSection(
                    title = "云端嵌入与向量索引",
                    footer = "修改云端嵌入参数后请先保存，再执行向量索引重建。",
                    modifier = Modifier.kiyoriSpotAnchor(KiyoriSettingsAnchor.MEMORY_CLOUD_EMBEDDING),
                ) {
                    KiyoriHubSwitchRow(
                        title = "启用云端 Embedding",
                        subtitle = "用于生成记忆语义向量以支持语义检索",
                        icon = Icons.Outlined.Cloud,
                        tinted = false,
                        checked = cloudEnabled,
                        onCheckedChange = { cloudEnabled = it },
                    )
                    if (cloudEnabled) {
                        KiyoriHubRowDivider(hasLeadingIcon = false)
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            KiyoriOutlinedTextField(
                                value = endpoint,
                                onValueChange = { endpoint = it.filterNot(Char::isWhitespace) },
                                label = { Text("Embedding 端点 URL") },
                                isError = !endpointValid,
                                supportingText = if (!endpointValid) {
                                    { Text("请输入以 http:// 或 https:// 开头的完整地址") }
                                } else null,
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                colors = kiyoriSettingsOutlinedTextFieldColors(),
                            )
                            KiyoriOutlinedTextField(
                                value = apiKey,
                                onValueChange = { apiKey = it },
                                label = { Text("API Key") },
                                singleLine = true,
                                visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { showApiKey = !showApiKey }) {
                                        Icon(
                                            imageVector = if (showApiKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                            contentDescription = if (showApiKey) "隐藏密钥" else "显示密钥",
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                colors = kiyoriSettingsOutlinedTextFieldColors(),
                            )
                            KiyoriOutlinedTextField(
                                value = model,
                                onValueChange = { model = it },
                                label = { Text("Embedding 模型名称") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                colors = kiyoriSettingsOutlinedTextFieldColors(),
                            )
                        }
                    }
                    KiyoriHubRowDivider(hasLeadingIcon = false)
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val usage = uiState.embeddingDimensionUsage
                        val indexed = (usage.memoryTotal - usage.memoryMissing).coerceAtLeast(0)
                        val usageSummary = when {
                            uiState.isEmbeddingUsageLoading -> "正在统计当前空间向量索引…"
                            !uiState.embeddingUsageError.isNullOrBlank() -> uiState.embeddingUsageError.orEmpty()
                            else -> "当前索引状态：已索引 $indexed / ${usage.memoryTotal} 条记忆"
                        }
                        Text(
                            text = usageSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                        if (uiState.isEmbeddingRebuildRunning) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = "正在重建向量索引（${uiState.embeddingRebuildProgress.processed}/${uiState.embeddingRebuildProgress.total}）…",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                            )
                        }
                        OutlinedButton(
                            enabled = !uiState.isEmbeddingRebuildRunning && !uiState.isSaving && cloudUnchanged && editedCloud.isReady(),
                            onClick = { viewModel.rebuildVectorIndex() },
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text("重建当前空间向量索引")
                        }
                    }
                }
            }
        }

        item(key = "memory_save_bar") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    enabled = canSave,
                    onClick = {
                        viewModel.saveSearchSettings(
                            newConfig = draftConfig,
                            newCloudConfig = editedCloud,
                            autoSaveIntervalMinutes = autoSaveMinutes.roundToInt(),
                            memoryExtractionCustomRules = customRules,
                            autoExtractReviewMode = reviewMode,
                            defaultStartupKind = startupKind,
                        )
                    },
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.Save, contentDescription = null)
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text(if (uiState.isSaving) "正在保存…" else "保存记忆设置")
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
    }

    if (confirmDiscard) {
        KiyoriConfirmDialog(
            title = "放弃未保存的记忆设置？",
            message = "当前空间的检索或云端嵌入草稿尚未保存，离开后将丢失这些改动。",
            confirmText = "放弃修改",
            dismissText = "继续编辑",
            onConfirm = {
                confirmDiscard = false
                navigation.onClick()
            },
            onDismiss = { confirmDiscard = false },
        )
    }
}
