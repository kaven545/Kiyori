package com.kiyori.feature.knowledge.screens.dialogs

import com.kiyori.ui.components.KiyoriCompactTextField

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.RadioButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextOverflow
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.CloudEmbeddingConfig
import com.ai.assistance.operit.data.model.DimensionCount
import com.ai.assistance.operit.data.model.EmbeddingDimensionUsage
import com.ai.assistance.operit.data.model.EmbeddingRebuildProgress
import com.ai.assistance.operit.data.model.MemoryScoreMode
import com.ai.assistance.operit.data.model.MemorySearchConfig
import com.ai.assistance.operit.data.model.MemorySearchPreset
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.preferences.MemorySearchSettingsPreferences
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryLibrarySettingsSheet(
    currentConfig: MemorySearchConfig,
    presetLabel: (MemorySearchPreset) -> Int,
    autoSaveIntervalMinutes: Int,
    memoryExtractionCustomRules: String,
    autoExtractReviewMode: String = MemorySearchSettingsPreferences.REVIEW_MODE_REVIEW_FIRST,
    defaultStartupKind: String = com.ai.assistance.operit.data.model.MemoryLibraryPolicy.ALL,
    cloudConfig: CloudEmbeddingConfig,
    dimensionUsage: EmbeddingDimensionUsage,
    rebuildProgress: EmbeddingRebuildProgress,
    error: String?,
    isRebuilding: Boolean,
    isSaving: Boolean = false,
    isUsageLoading: Boolean = false,
    onRetryUsage: () -> Unit = {},
    onDismiss: () -> Unit,
    onSave: (MemorySearchConfig, CloudEmbeddingConfig, Int, String, String, String) -> Unit,
    onRebuild: () -> Unit,
    onSimulateSearch: () -> Unit,
    showSimulation: Boolean,
    simulation: @Composable (MemorySearchConfig) -> Unit,
) {
    val currentLocale = LocalConfiguration.current.locales[0]
    var keywordWeight by rememberSaveable(currentConfig) { mutableFloatStateOf(currentConfig.keywordWeight) }
    var tagWeight by rememberSaveable(currentConfig) { mutableFloatStateOf(currentConfig.tagWeight) }
    var vectorWeight by rememberSaveable(currentConfig) { mutableFloatStateOf(currentConfig.vectorWeight) }
    var edgeWeight by rememberSaveable(currentConfig) { mutableFloatStateOf(currentConfig.edgeWeight) }
    var cognitiveWeight by rememberSaveable(currentConfig) { mutableFloatStateOf(currentConfig.cognitiveWeight) }
    var decayHalfLifeDays by rememberSaveable(currentConfig) { mutableFloatStateOf(currentConfig.decayHalfLifeDays.toFloat()) }
    var prioritizePinned by rememberSaveable(currentConfig) { mutableStateOf(currentConfig.prioritizePinned) }
    var scoreMode by rememberSaveable(currentConfig) { mutableStateOf(currentConfig.scoreMode) }
    var editedAutoSaveIntervalMinutes by rememberSaveable(autoSaveIntervalMinutes) {
        mutableFloatStateOf(autoSaveIntervalMinutes.toFloat())
    }
    var editedMemoryExtractionCustomRules by rememberSaveable(memoryExtractionCustomRules) {
        mutableStateOf(memoryExtractionCustomRules)
    }
    var editedReviewMode by rememberSaveable(autoExtractReviewMode) { mutableStateOf(autoExtractReviewMode) }
    var editedStartupKind by rememberSaveable(defaultStartupKind) { mutableStateOf(defaultStartupKind) }

    var cloudEnabled by remember(cloudConfig) { mutableStateOf(cloudConfig.enabled) }
    var endpoint by remember(cloudConfig) {
        mutableStateOf(cloudConfig.endpoint.filterNot { it.isWhitespace() })
    }
    var apiKey by remember(cloudConfig) { mutableStateOf(cloudConfig.apiKey) }
    var model by remember(cloudConfig) { mutableStateOf(cloudConfig.model) }
    var showApiKey by remember(cloudConfig) { mutableStateOf(false) }
    var cloudEndpointError by remember(cloudConfig) { mutableStateOf<String?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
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

    val context = LocalContext.current
    val apiPreferences = remember(context) { ApiPreferences.getInstance(context) }
    val automaticEnabled by apiPreferences.enableMemoryAutoUpdateFlow.collectAsState(initial = false)
    val settingsScope = rememberCoroutineScope()
    var automaticSaving by remember { mutableStateOf(false) }
    var automaticError by remember { mutableStateOf<String?>(null) }
    val automaticFailureText = stringResource(R.string.memory_automatic_save_failed)
    val endpointBlankError = stringResource(R.string.memory_embedding_cloud_endpoint_error_blank)
    val endpointSchemeError = stringResource(R.string.memory_embedding_cloud_endpoint_error_scheme)
    val endpointMultipleUrlsError = stringResource(R.string.memory_embedding_cloud_endpoint_error_multiple_urls)

    val editedCloudConfig = CloudEmbeddingConfig(
        enabled = cloudEnabled,
        endpoint = endpoint,
        apiKey = apiKey,
        model = model
    ).normalized()

    val cloudUnchanged = editedCloudConfig == cloudConfig.normalized()
    val rebuildEnabled = !isRebuilding && !isSaving && cloudUnchanged && editedCloudConfig.isReady()
    val draft = MemorySearchConfig(
        scoreMode, keywordWeight, tagWeight, vectorWeight, edgeWeight, cognitiveWeight,
        decayHalfLifeDays.roundToInt(), prioritizePinned,
    ).normalized()
    val cloudReady = editedCloudConfig.isReady()
    val hasSource = draft.hasCandidateSource(cloudReady)
    var section by rememberSaveable { mutableStateOf(SettingsPage.SEARCH) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    fun applyConfig(config: MemorySearchConfig) {
        scoreMode = config.scoreMode
        keywordWeight = config.keywordWeight
        tagWeight = config.tagWeight
        vectorWeight = config.vectorWeight
        edgeWeight = config.edgeWeight
        cognitiveWeight = config.cognitiveWeight
        decayHalfLifeDays = config.decayHalfLifeDays.toFloat()
        prioritizePinned = config.prioritizePinned
    }

    // The editor owns the draft while the simulator replaces its drawer. Secrets never enter saved state.
    if (showSimulation) {
        simulation(draft)
        return
    }

    val dirty = draft != currentConfig || !cloudUnchanged ||
        editedAutoSaveIntervalMinutes.roundToInt() != autoSaveIntervalMinutes ||
        editedMemoryExtractionCustomRules != memoryExtractionCustomRules ||
        editedReviewMode != autoExtractReviewMode || editedStartupKind != defaultStartupKind
    val missingVectorService = draft.vectorWeight > 0f && !cloudReady
    var showDiscard by remember { mutableStateOf(false) }
    if (showDiscard) {
        KiyoriAlertDialog(
            onDismissRequest = { showDiscard = false },
            title = { Text(stringResource(R.string.library_discard_title)) },
            text = { Text(stringResource(R.string.library_discard_message)) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.library_discard)) } },
            dismissButton = { TextButton(onClick = { showDiscard = false }) { Text(stringResource(R.string.library_keep_editing)) } },
        )
    }
    var usageRequested by remember { mutableStateOf(false) }
    LaunchedEffect(section) {
        if (section == SettingsPage.CLOUD && !usageRequested) {
            usageRequested = true
            onRetryUsage()
        }
        showApiKey = false
    }

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        confirmDismiss = {
            when {
                isSaving || automaticSaving -> false
                dirty -> { showDiscard = true; false }
                else -> true
            }
        },
    ) { dismiss ->
        KiyoriDrawerScaffold(
            title = stringResource(R.string.library_settings),
            onClose = dismiss,
            scrollableContent = false,
            footer = {
                // 主操作靠右，与编辑抽屉的“取消 / 保存”保持同一侧，拇指落点不随面板变化。
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (section == SettingsPage.SEARCH) OutlinedButton(
                        enabled = !isSaving && !isRebuilding && draft != MemorySearchConfig(),
                        onClick = {
                            applyConfig(MemorySearchConfig())
                            section = SettingsPage.SEARCH
                            advanced = false
                        }
                    ) {
                        Text(stringResource(R.string.memory_preset_reset))
                    }
                    Button(
                        enabled = dirty && !isSaving && !isRebuilding && !automaticSaving && hasSource &&
                            !missingVectorService && (!cloudEnabled || cloudReady),
                        onClick = {
                            val endpointValidationError = validateCloudEmbeddingEndpoint(
                                endpoint = endpoint,
                                blankError = endpointBlankError,
                                schemeError = endpointSchemeError,
                                multipleUrlsError = endpointMultipleUrlsError
                            )
                            if (cloudEnabled && (!cloudReady || endpointValidationError != null)) {
                                section = SettingsPage.CLOUD
                                cloudEndpointError = endpointValidationError
                                return@Button
                            }

                            cloudEndpointError = null
                            onSave(
                                draft,
                                editedCloudConfig,
                                editedAutoSaveIntervalMinutes.roundToInt(),
                                editedMemoryExtractionCustomRules,
                                editedReviewMode,
                                editedStartupKind,
                            )
                        }
                    ) {
                        Text(stringResource(R.string.memory_save))
                    }
                }
            },
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                SettingsPage.entries.forEachIndexed { index, page ->
                    SegmentedButton(
                        selected = section == page,
                        onClick = { section = page },
                        enabled = !isSaving,
                        shape = SegmentedButtonDefaults.itemShape(index, SettingsPage.entries.size),
                        icon = {},
                    ) { Text(stringResource(page.title)) }
                }
            }
            key(section) {
                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (missingVectorService) {
                        Text(
                            stringResource(R.string.memory_weights_need_cloud),
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                        )
                        if (section != SettingsPage.SEARCH) {
                            TextButton(onClick = { section = SettingsPage.SEARCH }) {
                                Text(stringResource(R.string.memory_preset_title))
                            }
                        }
                    } else if (!hasSource) {
                        Text(stringResource(R.string.memory_no_search_source), color = MaterialTheme.colorScheme.error)
                    }
                    when (section) {
                        SettingsPage.SEARCH -> {
                            PresetSelector(
                                presetLabel = presetLabel,
                                draft = draft,
                                cloudReady = cloudReady,
                                onConfig = ::applyConfig,
                                onCloud = { section = SettingsPage.CLOUD },
                            )
                            if (draft.vectorWeight > 0f && !cloudUnchanged && cloudReady) {
                                Text(stringResource(R.string.memory_preset_cloud_required), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error)
                            }
                            OutlinedButton(
                                onClick = onSimulateSearch,
                                enabled = !isSaving && hasSource && (draft.vectorWeight == 0f || (cloudReady && cloudUnchanged)),
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.memory_preset_try)) }
                            TextButton(onClick = { advanced = !advanced }, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(if (advanced) R.string.memory_preset_hide else R.string.memory_preset_adjust))
                            }
                            if (advanced) {
                                Text(stringResource(R.string.memory_preset_help), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                SettingsSection(title = stringResource(R.string.memory_search_weight_section)) {
                                    Text(
                                        text = stringResource(R.string.library_score_mode_title),
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                        val modes = listOf(
                                            MemoryScoreMode.BALANCED to R.string.library_score_mode_balanced,
                                            MemoryScoreMode.KEYWORD_FIRST to R.string.library_score_mode_keyword,
                                            MemoryScoreMode.SEMANTIC_FIRST to R.string.library_score_mode_semantic,
                                        )
                                        modes.forEachIndexed { index, (modeValue, labelRes) ->
                                            SegmentedButton(
                                                selected = scoreMode == modeValue,
                                                onClick = { scoreMode = modeValue },
                                                shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                                                icon = {},
                                            ) {
                                                Text(
                                                    text = stringResource(labelRes),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                    SliderSettingItem(
                                        title = stringResource(R.string.memory_search_keyword_weight),
                                        hint = stringResource(R.string.memory_weight_keyword_hint),
                                        value = keywordWeight,
                                        valueText = String.format(currentLocale, "%.2f", keywordWeight),
                                        valueRange = 0.0f..20.0f,
                                        onValueChange = { keywordWeight = it }
                                    )
                                    SliderSettingItem(
                                        title = stringResource(R.string.memory_search_tag_weight),
                                        hint = stringResource(R.string.memory_weight_tag_hint),
                                        value = tagWeight,
                                        valueText = String.format(currentLocale, "%.2f", tagWeight),
                                        valueRange = 0.0f..20.0f,
                                        onValueChange = { tagWeight = it }
                                    )
                                    SliderSettingItem(
                                        title = stringResource(R.string.memory_search_vector_weight),
                                        hint = stringResource(R.string.memory_weight_vector_hint),
                                        value = vectorWeight,
                                        valueText = String.format(currentLocale, "%.2f", vectorWeight),
                                        valueRange = 0.0f..2.0f,
                                        onValueChange = { vectorWeight = it }
                                    )
                                    SliderSettingItem(
                                        title = stringResource(R.string.memory_search_edge_weight),
                                        hint = stringResource(R.string.memory_weight_edge_hint),
                                        value = edgeWeight,
                                        valueText = String.format(currentLocale, "%.2f", edgeWeight),
                                        valueRange = 0.0f..2.0f,
                                        onValueChange = { edgeWeight = it }
                                    )
                                }

                                SettingsSection(title = stringResource(R.string.library_cognitive_settings_title)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = stringResource(R.string.library_prioritize_pinned),
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Switch(
                                            checked = prioritizePinned,
                                            onCheckedChange = { prioritizePinned = it },
                                        )
                                    }
                                    SliderSettingItem(
                                        title = stringResource(R.string.library_cognitive_weight),
                                        hint = stringResource(R.string.memory_weight_cognitive_hint),
                                        value = cognitiveWeight,
                                        valueText = String.format(currentLocale, "%.2f", cognitiveWeight),
                                        valueRange = 0.0f..2.0f,
                                        onValueChange = { cognitiveWeight = it }
                                    )
                                    SliderSettingItem(
                                        title = stringResource(R.string.library_decay_half_life),
                                        hint = stringResource(R.string.memory_weight_decay_hint),
                                        value = decayHalfLifeDays,
                                        valueText = stringResource(R.string.library_decay_half_life_value, decayHalfLifeDays.roundToInt()),
                                        valueRange = MemoryCognitivePolicy.MIN_DECAY_HALF_LIFE_DAYS.toFloat()..MemoryCognitivePolicy.MAX_DECAY_HALF_LIFE_DAYS.toFloat(),
                                        onValueChange = { decayHalfLifeDays = it }
                                    )
                                }
                            }
                        }
                        SettingsPage.AUTOMATIC -> {
                            SettingsSection(title = stringResource(R.string.memory_auto_save_settings_title)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(stringResource(R.string.library_auto_save), modifier = Modifier.weight(1f))
                                    Switch(checked = automaticEnabled, enabled = !automaticSaving && !isSaving, onCheckedChange = { enabled ->
                                        if (!automaticSaving) {
                                            automaticSaving = true
                                            automaticError = null
                                            settingsScope.launch {
                                                try { apiPreferences.saveEnableMemoryAutoUpdate(enabled) }
                                                catch (cancelled: CancellationException) { throw cancelled }
                                                catch (failure: Exception) {
                                                    AppLogger.e("MemorySettings", "Unable to save automatic memory preference", failure)
                                                    automaticError = automaticFailureText
                                                } finally { automaticSaving = false }
                                            }
                                        }
                                    })
                                }
                                automaticError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                                Text(stringResource(R.string.library_auto_hint), style = MaterialTheme.typography.bodySmall)
                                    Text(stringResource(R.string.library_settings_auto_hint), style = MaterialTheme.typography.bodySmall)
                                SliderSettingItem(
                                    title = stringResource(R.string.memory_auto_save_interval_minutes),
                                    value = editedAutoSaveIntervalMinutes,
                                    valueText = stringResource(
                                        R.string.memory_auto_save_interval_value,
                                        editedAutoSaveIntervalMinutes.roundToInt(),
                                        MemorySearchSettingsPreferences.MIN_AUTO_SAVE_INTERVAL_MINUTES,
                                        MemorySearchSettingsPreferences.MAX_AUTO_SAVE_INTERVAL_MINUTES
                                    ),
                                    valueRange = MemorySearchSettingsPreferences.MIN_AUTO_SAVE_INTERVAL_MINUTES.toFloat()..
                                        MemorySearchSettingsPreferences.MAX_AUTO_SAVE_INTERVAL_MINUTES.toFloat(),
                                    steps = MemorySearchSettingsPreferences.MAX_AUTO_SAVE_INTERVAL_MINUTES -
                                        MemorySearchSettingsPreferences.MIN_AUTO_SAVE_INTERVAL_MINUTES - 1,
                                    onValueChange = { editedAutoSaveIntervalMinutes = it }
                                )
                                Text(
                                    text = stringResource(
                                        R.string.memory_auto_save_interval_hint,
                                        MemorySearchSettingsPreferences.MIN_AUTO_SAVE_INTERVAL_MINUTES,
                                        MemorySearchSettingsPreferences.MAX_AUTO_SAVE_INTERVAL_MINUTES,
                                        MemorySearchSettingsPreferences.DEFAULT_AUTO_SAVE_INTERVAL_MINUTES
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                KiyoriCompactTextField(
                                    value = editedMemoryExtractionCustomRules,
                                    onValueChange = { editedMemoryExtractionCustomRules = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = {
                                        Text(stringResource(R.string.memory_extraction_custom_rules))
                                    },
                                    placeholder = {
                                        Text(stringResource(R.string.memory_extraction_custom_rules_placeholder))
                                    },
                                    minLines = 4,
                                    shape = KiyoriUiShapes.field,
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Text(
                                    text = stringResource(R.string.library_extract_review_mode_title),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    val reviewOptions = listOf(
                                        MemorySearchSettingsPreferences.REVIEW_MODE_REVIEW_FIRST to R.string.library_extract_review_first,
                                        MemorySearchSettingsPreferences.REVIEW_MODE_DIRECT_NEW_ONLY to R.string.library_extract_direct_new,
                                    )
                                    reviewOptions.forEachIndexed { idx, (modeKey, labelRes) ->
                                        SegmentedButton(
                                            selected = editedReviewMode == modeKey,
                                            onClick = { editedReviewMode = modeKey },
                                            shape = SegmentedButtonDefaults.itemShape(idx, reviewOptions.size),
                                            icon = {},
                                        ) {
                                            Text(
                                                text = stringResource(labelRes),
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = stringResource(
                                        if (editedReviewMode == MemorySearchSettingsPreferences.REVIEW_MODE_REVIEW_FIRST)
                                            R.string.library_extract_review_first_hint
                                        else R.string.library_extract_direct_new_hint
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = stringResource(R.string.library_startup_view_title),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    val startupOptions = listOf(
                                        com.ai.assistance.operit.data.model.MemoryLibraryPolicy.ALL to R.string.library_all,
                                        com.ai.assistance.operit.data.model.MemoryLibraryPolicy.MEMORY to R.string.library_memories,
                                        com.ai.assistance.operit.data.model.MemoryLibraryPolicy.DIARY to R.string.library_diaries,
                                        com.ai.assistance.operit.data.model.MemoryLibraryPolicy.KNOWLEDGE to R.string.library_knowledge,
                                    )
                                    startupOptions.forEachIndexed { idx, (kindKey, labelRes) ->
                                        SegmentedButton(
                                            selected = editedStartupKind == kindKey,
                                            onClick = { editedStartupKind = kindKey },
                                            shape = SegmentedButtonDefaults.itemShape(idx, startupOptions.size),
                                            icon = {},
                                        ) {
                                            Text(
                                                text = stringResource(labelRes),
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        SettingsPage.CLOUD -> {
                            if (cloudEnabled && !cloudReady) {
                                Text(stringResource(R.string.memory_cloud_missing), color = MaterialTheme.colorScheme.error)
                            }
                            SettingsSection(title = stringResource(R.string.memory_embedding_cloud_title)) {
                                Text(stringResource(R.string.library_cloud_notice), style = MaterialTheme.typography.bodySmall)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = stringResource(R.string.memory_embedding_cloud_enable),
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            text = if (editedCloudConfig.isReady()) editedCloudConfig.model else stringResource(R.string.not_configured),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (editedCloudConfig.isReady()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = cloudEnabled,
                                        enabled = !isRebuilding && !isSaving,
                                        onCheckedChange = { cloudEnabled = it; showApiKey = false }
                                    )
                                }

                                Text(
                                    stringResource(R.string.memory_cloud_disclosure),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (cloudEnabled) {
                                    KiyoriCompactTextField(
                                        value = endpoint,
                                        onValueChange = {
                                            endpoint = it.filterNot { char -> char.isWhitespace() }
                                            cloudEndpointError = null
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text(stringResource(R.string.memory_embedding_cloud_endpoint)) },
                                        isError = cloudEndpointError != null,
                                        supportingText = cloudEndpointError?.let { errorText ->
                                            { Text(errorText) }
                                        },
                                        singleLine = true,
                                        shape = KiyoriUiShapes.field,
                                    )
                                    KiyoriCompactTextField(
                                        value = apiKey,
                                        onValueChange = { apiKey = it },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text(stringResource(R.string.memory_embedding_cloud_api_key)) },
                                        singleLine = true,
                                        visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                                        trailingIcon = {
                                            IconButton(onClick = { showApiKey = !showApiKey }) {
                                                Icon(
                                                    imageVector = if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                    contentDescription = stringResource(if (showApiKey) R.string.hide_api_key else R.string.show_api_key)
                                                )
                                            }
                                        },
                                        shape = KiyoriUiShapes.field,
                                    )
                                    KiyoriCompactTextField(
                                        value = model,
                                        onValueChange = { model = it },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text(stringResource(R.string.memory_embedding_cloud_model)) },
                                        singleLine = true,
                                        shape = KiyoriUiShapes.field,
                                    )
                                } else {
                                    Text(
                                        text = stringResource(R.string.memory_cloud_off),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            SettingsSection(title = stringResource(R.string.memory_embedding_dimension_usage)) {
                                if (isUsageLoading) {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    Text(stringResource(R.string.library_index_usage_loading))
                                }
                                TextButton(onClick = onRetryUsage, enabled = !isUsageLoading && !isRebuilding) {
                                    Text(stringResource(R.string.library_refresh))
                                }
                                DimensionUsageBlock(
                                    title = stringResource(
                                        R.string.memory_embedding_dimension_memory_summary,
                                        dimensionUsage.memoryTotal,
                                        dimensionUsage.memoryMissing
                                    ),
                                    dimensions = dimensionUsage.memoryDimensions
                                )

                                DimensionUsageBlock(
                                    title = stringResource(
                                        R.string.memory_embedding_dimension_chunk_summary,
                                        dimensionUsage.chunkTotal,
                                        dimensionUsage.chunkMissing
                                    ),
                                    dimensions = dimensionUsage.chunkDimensions
                                )

                                if (editedCloudConfig != cloudConfig.normalized()) Text(stringResource(R.string.library_rebuild_requires_save), style = MaterialTheme.typography.bodySmall)
                                OutlinedButton(
                                    onClick = onRebuild,
                                    enabled = rebuildEnabled,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(stringResource(R.string.memory_embedding_rebuild_action))
                                }

                                if (!error.isNullOrBlank()) {
                                    Text(
                                        text = error,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }

                                if (isRebuilding || rebuildProgress.total > 0) {
                                    val progressValue = rebuildProgress.fraction.coerceIn(0f, 1f)
                                    val progressPercent = (progressValue * 100f).roundToInt()
                                    LinearProgressIndicator(
                                        progress = { progressValue },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        text = "$progressPercent%",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.memory_embedding_rebuild_progress,
                                            rebuildProgress.processed,
                                            rebuildProgress.total,
                                            rebuildProgress.failed,
                                            stageText(rebuildProgress.currentStage)
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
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

private enum class SettingsPage(val title: Int) {
    SEARCH(R.string.memory_settings_search),
    AUTOMATIC(R.string.memory_settings_organize),
    CLOUD(R.string.memory_settings_cloud),
}

@Composable
private fun PresetSelector(
    presetLabel: (MemorySearchPreset) -> Int,
    draft: MemorySearchConfig,
    cloudReady: Boolean,
    onConfig: (MemorySearchConfig) -> Unit,
    onCloud: () -> Unit,
) {
    val active = MemorySearchPreset.matching(draft)
    Column(modifier = Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(if (active == null) R.string.memory_preset_custom else R.string.memory_preset_title),
            style = MaterialTheme.typography.titleMedium,
        )
        for (preset in MemorySearchPreset.entries) {
            val label = presetLabel(preset)
            val hint = when (preset) {
                MemorySearchPreset.EVERYDAY -> R.string.memory_preset_everyday_hint
                MemorySearchPreset.PRECISE -> R.string.memory_preset_precise_hint
                MemorySearchPreset.CONTINUITY -> R.string.memory_preset_continuity_hint
                MemorySearchPreset.SEMANTIC -> R.string.memory_preset_semantic_hint
            }
            val selected = active == preset
            val enabled = preset != MemorySearchPreset.SEMANTIC || cloudReady
            Row(
                modifier = Modifier.fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .clip(KiyoriUiShapes.control)
                    .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
                    .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = { onConfig(preset.config) })
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(stringResource(label), style = MaterialTheme.typography.titleSmall,
                        color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface)
                    Text(stringResource(hint), style = MaterialTheme.typography.bodySmall,
                        color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                RadioButton(selected = selected, onClick = null, enabled = enabled)
            }
        }
        if (!cloudReady) {
            TextButton(onClick = onCloud) { Text(stringResource(R.string.memory_preset_configure_cloud)) }
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f)
        ),
        shape = KiyoriUiShapes.control
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            content()
        }
    }
}

@Composable
private fun DimensionUsageBlock(
    title: String,
    dimensions: List<DimensionCount>
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (dimensions.isEmpty()) {
            Text(
                text = stringResource(R.string.memory_embedding_dimension_none),
                style = MaterialTheme.typography.bodySmall
            )
        } else {
            // 走 stringResource 才会跟随 Compose 的配置变化重组，直接用 Context 会留住旧语言。
            // joinToString 不是 inline 函数，它的 lambda 里不能调用 @Composable；先用 inline 的 map 取值。
            val compact = dimensions.map { item ->
                stringResource(R.string.memory_embedding_dimension_item, item.dimension, item.count)
            }.joinToString(separator = "  ·  ")
            Text(
                text = compact,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
private fun SliderSettingItem(
    title: String,
    value: Float,
    valueText: String,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    hint: String? = null,
    onValueChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (hint != null) {
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps
        )
    }
}

@Composable
private fun stageText(stage: String): String {
    return when (stage) {
        "preparing" -> stringResource(R.string.memory_embedding_stage_preparing)
        "memory_embedding" -> stringResource(R.string.memory_embedding_stage_memory_embedding)
        "chunk_embedding" -> stringResource(R.string.memory_embedding_stage_chunk_embedding)
        "memory_index" -> stringResource(R.string.memory_embedding_stage_memory_index)
        "chunk_index" -> stringResource(R.string.memory_embedding_stage_chunk_index)
        "done" -> stringResource(R.string.memory_embedding_stage_done)
        else -> stage
    }
}

private fun validateCloudEmbeddingEndpoint(
    endpoint: String,
    blankError: String,
    schemeError: String,
    multipleUrlsError: String
): String? {
    if (endpoint.isBlank()) return blankError
    if (!endpoint.startsWith("http://") && !endpoint.startsWith("https://")) return schemeError

    val urlMatches = Regex("https?://").findAll(endpoint).count()
    if (urlMatches > 1) return multipleUrlsError

    return null
}
