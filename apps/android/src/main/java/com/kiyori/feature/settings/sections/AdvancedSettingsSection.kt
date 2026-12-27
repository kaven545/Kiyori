package com.kiyori.feature.settings.sections

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.data.model.ApiKeyAvailabilityStatus
import com.ai.assistance.operit.data.model.ApiKeyInfo
import com.ai.assistance.operit.data.model.ModelConfigData
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.settings.ModelConfigSaveCoordinator
import com.kiyori.feature.settings.RegisterModelConfigSaveAction
import com.kiyori.ui.components.settings.workspace.AssistantSections
import com.kiyori.ui.components.settings.workspace.AssistantStatusPill
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.api.chat.llmprovider.ApiKeyPoolAvailabilityTester
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.kiyoriIconColor
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import com.kiyori.ui.components.settings.SettingsTextField
import java.util.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class RequestQueueLimits(val perMinute: Int, val concurrent: Int)

internal data class RequestQueueInput(val perMinute: String, val concurrent: String) {
    private fun parse(text: String): Int? = when {
        text.isEmpty() -> 0
        text.all(Char::isDigit) -> text.toIntOrNull()
        else -> null
    }

    fun limits(): RequestQueueLimits? {
        val minute = parse(perMinute) ?: return null
        val parallel = parse(concurrent) ?: return null
        return RequestQueueLimits(minute, parallel)
    }

    // 配置回显只更新仍与旧值一致的字段，不能覆盖等待纠正的输入。
    fun sync(previous: RequestQueueLimits, next: RequestQueueLimits): RequestQueueInput {
        fun field(text: String, old: Int, new: Int) =
            if (old != new && parse(text) == old) new.takeIf { it > 0 }?.toString().orEmpty() else text
        return RequestQueueInput(
            field(perMinute, previous.perMinute, next.perMinute),
            field(concurrent, previous.concurrent, next.concurrent),
        )
    }
}

internal class RequestQueueEditor(
    initial: RequestQueueLimits,
    private val write: suspend (RequestQueueLimits) -> Unit,
    private val refresh: suspend () -> Unit,
) {
    private val mutex = Mutex()
    private var saved = initial
    private var refreshPending = false
    val input = MutableStateFlow(
        RequestQueueInput(
            initial.perMinute.takeIf { it > 0 }?.toString().orEmpty(),
            initial.concurrent.takeIf { it > 0 }?.toString().orEmpty(),
        )
    )

    suspend fun sync(next: RequestQueueLimits) = mutex.withLock {
        input.update { it.sync(saved, next) }
        saved = next
    }

    suspend fun save() = mutex.withLock {
        // 手动保存与防抖共用此处。等锁期间用户可能继续输入，必须在锁内重读整组。
        val limits = requireNotNull(input.value.limits())
        if (limits != saved) {
            write(limits)
            saved = limits
            refreshPending = true
        }
        // 配置已写入但服务刷新失败时，下一次保存只重试刷新。
        if (refreshPending) {
            refresh()
            refreshPending = false
        }
    }

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    suspend fun autoSave(onFailure: (Exception) -> Unit) {
        input.debounce(700).collect {
            try {
                save()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                onFailure(error)
            }
        }
    }
}

@Composable
fun AdvancedSettingsSection(
    config: ModelConfigData,
    configManager: ModelConfigManager,
    saveCoordinator: ModelConfigSaveCoordinator,
    keyAvailabilityTester: ApiKeyPoolAvailabilityTester,
    showNotification: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val latestConfig by rememberUpdatedState(config)

    var useApiKeyPool by remember(config.id) { mutableStateOf(config.useMultipleApiKeys) }
    var apiKeyPool by remember(config.id) { mutableStateOf(config.apiKeyPool) }
    var keyPoolProviderId by remember(config.id) { mutableStateOf(config.apiProviderTypeId) }
    var showRequestQueueControls by remember(config.id) { mutableStateOf(false) }
    val configId = config.id
    val queueLimits = RequestQueueLimits(
        config.requestLimitPerMinute.coerceAtLeast(0),
        config.maxConcurrentRequests.coerceAtLeast(0),
    )
    val queueEditor = remember(configId, configManager) {
        RequestQueueEditor(
            initial = queueLimits,
            write = { limits ->
                configManager.updateRequestQueueSettings(configId, limits.perMinute, limits.concurrent)
            },
            refresh = { EnhancedAIService.refreshAllServices(configManager.appContext) },
        )
    }
    val queueInput by queueEditor.input.collectAsState()

    val owner = config.id to config.apiProviderTypeId
    var showAddKeyDialog by remember(owner) { mutableStateOf(false) }
    var editingKey by remember(owner) { mutableStateOf<ApiKeyInfo?>(null) }
    var deletingKey by remember(owner) { mutableStateOf<ApiKeyInfo?>(null) }
    var showClearPoolConfirmDialog by remember(owner) { mutableStateOf(false) }
    var showExportKeysConfirmDialog by remember(owner) { mutableStateOf(false) }
    var importing by remember(owner) { mutableStateOf(false) }
    var importOwner by rememberSaveable { mutableStateOf(listOf<String>()) }
    var exportOwner by rememberSaveable { mutableStateOf(listOf<String>()) }
    val keyTestState by keyAvailabilityTester.state.collectAsState()
    var saving by remember(owner) { mutableStateOf(false) }
    val canEdit = !keyTestState.running && !importing && !saving
    val keyPoolSaveMutex = remember(config.id) { Mutex() }

    data class ApiKeyPoolSaveState(
        val useMultipleApiKeys: Boolean,
        val apiKeyPool: List<ApiKeyInfo>
    )

    fun buildApiKeyPoolSaveState() =
        ApiKeyPoolSaveState(
            useMultipleApiKeys = useApiKeyPool,
            apiKeyPool = apiKeyPool
        )

    suspend fun persistCurrentApiKeyPool(): Boolean =
        keyPoolSaveMutex.withLock {
            val latest = configManager.getModelConfig(config.id) ?: return@withLock false
            if (latest.apiProviderTypeId != keyPoolProviderId) {
                // Provider switch in another section clears the stored pool. Never write this
                // section's stale local keys back into the new provider's config.
                keyPoolProviderId = latest.apiProviderTypeId
                useApiKeyPool = latest.useMultipleApiKeys
                apiKeyPool = latest.apiKeyPool
                return@withLock false
            }
            val state = buildApiKeyPoolSaveState()
            configManager.updateApiKeyPoolSettings(
                configId = config.id,
                useMultipleApiKeys = state.useMultipleApiKeys,
                apiKeyPool = state.apiKeyPool
            )
            EnhancedAIService.refreshAllServices(configManager.appContext)
            true
        }

    fun saveChanges(success: String = localizedResources.getString(R.string.advanced_settings_saved)) {
        saving = true
        scope.launch {
            try {
                keyAvailabilityTester.pauseAndJoin()
                if (persistCurrentApiKeyPool()) {
                    showNotification(success)
                } else {
                    showNotification(localizedResources.getString(R.string.save_failed))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e("AdvancedSettingsSection", "operation AdvancedSettingsSection failed type=${e.javaClass.simpleName}")
                showNotification(localizedResources.getString(R.string.save_failed))
            } finally {
                saving = false
            }
        }
    }

    RegisterModelConfigSaveAction(
        coordinator = saveCoordinator,
        key = "api-key-pool:${config.id}"
    ) { showSuccess ->
        keyAvailabilityTester.pauseAndJoin()
        val current = latestConfig
        val state = buildApiKeyPoolSaveState()
        if (
            state.useMultipleApiKeys != current.useMultipleApiKeys ||
                state.apiKeyPool != current.apiKeyPool
        ) {
            check(persistCurrentApiKeyPool()) { localizedResources.getString(R.string.save_failed) }
        }
        if (showSuccess) {
            showNotification(localizedResources.getString(R.string.advanced_settings_saved))
        }
    }

    RegisterModelConfigSaveAction(
        coordinator = saveCoordinator,
        key = "request-queue:${config.id}"
    ) { queueEditor.save() }

    LaunchedEffect(
        config.id,
        config.apiProviderTypeId,
        config.useMultipleApiKeys,
        config.apiKeyPool
    ) {
        keyPoolProviderId = config.apiProviderTypeId
        useApiKeyPool = config.useMultipleApiKeys
        apiKeyPool = config.apiKeyPool
    }
    LaunchedEffect(queueEditor, queueLimits) {
        queueEditor.sync(queueLimits)
    }

    LaunchedEffect(queueEditor) {
        queueEditor.autoSave {
            showNotification(localizedResources.getString(R.string.save_failed))
        }
    }

    val exportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (owner.toList() != exportOwner) {
            showNotification(localizedResources.getString(R.string.assistant_ws_pool_changed))
            return@rememberLauncherForActivityResult
        }
        val snapshot = apiKeyPool
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt"))
                        .bufferedWriter().use { writer ->
                            snapshot.forEachIndexed { index, entry ->
                                if (index > 0) writer.newLine()
                                writer.write(entry.key)
                            }
                        }
                }
                showNotification(localizedResources.getString(R.string.exported_keys_count, snapshot.size))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showNotification(localizedResources.getString(R.string.export_keys_failed))
            }
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (importOwner != owner.toList() || !canEdit) {
            showNotification(localizedResources.getString(R.string.assistant_ws_pool_changed))
            return@rememberLauncherForActivityResult
        }
        importing = true
        scope.launch {
            try {
                val keys = withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().useLines { lines ->
                        lines.map { it.removePrefix("\uFEFF").trim() }
                            .filter { it.isNotEmpty() && it.none(Char::isWhitespace) }
                            .toCollection(linkedSetOf<String>())
                    }
                }
                if (owner != (latestConfig.id to latestConfig.apiProviderTypeId) || keyAvailabilityTester.isRunning()) {
                    showNotification(localizedResources.getString(R.string.assistant_ws_pool_changed))
                    return@launch
                }
                if (keys.isEmpty()) {
                    showNotification(localizedResources.getString(R.string.no_valid_keys_found))
                    return@launch
                }
                apiKeyPool.forEach { keys.remove(it.key) }
                if (keys.isEmpty()) {
                    showNotification(localizedResources.getString(R.string.assistant_ws_pool_duplicates))
                    return@launch
                }
                val newKeys = keys.mapIndexed { index, key ->
                    ApiKeyInfo(
                        id = UUID.randomUUID().toString(),
                        name = localizedResources.getString(R.string.assistant_ws_pool_entry, apiKeyPool.size + index + 1),
                        key = key,
                        isEnabled = true,
                    )
                }
                apiKeyPool = apiKeyPool + newKeys
                saveChanges(localizedResources.getString(R.string.imported_keys_count, newKeys.size))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showNotification(localizedResources.getString(R.string.batch_import_failed))
            } finally {
                importing = false
            }
        }
    }

    val settingsColors = LocalKiyoriSettingsColors.current
    KiyoriSettingsGroupCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.advanced_settings),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                shape = KiyoriUiShapes.control,
                color = settingsColors.pageBackground,
                border = BorderStroke(0.6.dp, settingsColors.divider),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showRequestQueueControls = !showRequestQueueControls },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.request_queue_controls),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.request_queue_controls_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector =
                                if (showRequestQueueControls) Icons.Default.KeyboardArrowUp
                                else Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    AnimatedVisibility(
                        visible = showRequestQueueControls,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SettingsTextField(
                                title = stringResource(R.string.request_limit_per_minute),
                                subtitle = stringResource(R.string.request_limit_per_minute_desc),
                                value = queueInput.perMinute,
                                onValueChange = { text ->
                                    queueEditor.input.update { it.copy(perMinute = text) }
                                },
                                placeholder = "0",
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                    imeAction = ImeAction.Next
                                )
                            )

                            SettingsTextField(
                                title = stringResource(R.string.max_concurrent_requests),
                                subtitle = stringResource(R.string.max_concurrent_requests_desc),
                                value = queueInput.concurrent,
                                onValueChange = { text ->
                                    queueEditor.input.update { it.copy(concurrent = text) }
                                },
                                placeholder = "0",
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                    imeAction = ImeAction.Done
                                )
                            )
                            if (queueInput.limits() == null) {
                                Text(
                                    text = "${stringResource(R.string.must_be_integer)} (0–${Int.MAX_VALUE})",
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }

            // API Key Pool Toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .clickable {
                        useApiKeyPool = !useApiKeyPool
                        saveChanges()
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.use_api_key_pool),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        stringResource(R.string.api_key_pool_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                com.kiyori.ui.components.KiyoriSwitch(
                    checked = useApiKeyPool,
                    enabled = canEdit,
                    onCheckedChange = {
                        useApiKeyPool = it
                        saveChanges()
                    }
                )
            }

            // API Key Pool Management UI
            AnimatedVisibility(
                visible = useApiKeyPool,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

                    if (apiKeyPool.isEmpty()) {
                        Text(
                            stringResource(R.string.api_key_pool_empty),
                            modifier = Modifier.padding(vertical = 8.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        key(owner) {
                            KeyPoolBrowser(
                                pool = apiKeyPool,
                                enabled = canEdit,
                                onEdit = { editingKey = it },
                                onDelete = { deletingKey = it },
                            )
                        }
                        Spacer(Modifier.height(12.dp))

                        if (keyTestState.running && keyTestState.totalToTest > 0) {
                            Text(
                                text = stringResource(
                                    R.string.api_key_pool_test_run_progress,
                                    keyTestState.tested,
                                    keyTestState.totalToTest
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (!keyTestState.lastError.isNullOrBlank()) {
                            Text(
                                text = stringResource(R.string.api_key_pool_test_failed, keyTestState.lastError ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        val concurrency = 5
                                        keyAvailabilityTester.startOrResume(
                                            context = context,
                                            baseConfig = config,
                                            useMultipleApiKeys = useApiKeyPool,
                                            apiKeyPool = apiKeyPool,
                                            concurrency = concurrency,
                                            onPoolUpdated = {
                                                apiKeyPool = it
                                            }
                                        )
                                    }
                                },
                                enabled = canEdit && apiKeyPool.any {
                                    it.isEnabled && it.availabilityStatus == ApiKeyAvailabilityStatus.UNTESTED
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    if (keyTestState.paused) {
                                        stringResource(R.string.api_key_pool_test_continue)
                                    } else {
                                        stringResource(R.string.api_key_pool_test_start)
                                    }
                                )
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            OutlinedButton(
                                onClick = { keyAvailabilityTester.pause() },
                                enabled = keyTestState.running,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.api_key_pool_test_pause))
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        OutlinedButton(
                            enabled = canEdit,
                            onClick = {
                                apiKeyPool = apiKeyPool.map {
                                    it.copy(availabilityStatus = ApiKeyAvailabilityStatus.UNTESTED)
                                }
                                saveChanges()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.api_key_pool_clear_marks))
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        enabled = canEdit,
                        onClick = { showAddKeyDialog = true },
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.add_api_key))
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            enabled = canEdit,
                            onClick = {
                                importOwner = owner.toList()
                                filePickerLauncher.launch("text/*")
                            },
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Outlined.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.batch_import_keys),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        OutlinedButton(
                            enabled = apiKeyPool.isNotEmpty() && !importing,
                            onClick = {
                                showExportKeysConfirmDialog = true
                            },
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Outlined.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.export_keys),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (apiKeyPool.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))

                        OutlinedButton(
                            enabled = canEdit,
                            onClick = { showClearPoolConfirmDialog = true },
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                        ) {
                            Icon(Icons.Outlined.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.clear_api_key_pool))
                        }
                    }
                    
                    Text(
                        text = stringResource(R.string.import_format_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp, start = 8.dp, end = 8.dp)
                    )
                }
            }
        }
    }

    deletingKey?.let { entry ->
        val position = apiKeyPool.indexOfFirst { it.id == entry.id }
        KiyoriConfirmDialog(
            title = stringResource(R.string.delete_api_key),
            message = stringResource(R.string.assistant_ws_pool_delete, keyLabel(entry, position)),
            confirmText = stringResource(R.string.confirm_delete),
            destructive = true,
            confirmEnabled = canEdit && position >= 0,
            onConfirm = {
                apiKeyPool = apiKeyPool.filterNot { it.id == entry.id }
                deletingKey = null
                saveChanges()
            },
            onDismiss = { deletingKey = null },
        )
    }

    if (showClearPoolConfirmDialog) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.clear_api_key_pool),
            message = stringResource(R.string.clear_api_key_pool_confirm_message, apiKeyPool.size),
            confirmText = stringResource(R.string.confirm_delete),
            destructive = true,
            confirmEnabled = canEdit && apiKeyPool.isNotEmpty(),
            onConfirm = {
                apiKeyPool = emptyList()
                showClearPoolConfirmDialog = false
                saveChanges(localizedResources.getString(R.string.api_key_pool_cleared))
            },
            onDismiss = { showClearPoolConfirmDialog = false },
        )
    }

    if (showExportKeysConfirmDialog) {
        KiyoriAlertDialog(
            onDismissRequest = { showExportKeysConfirmDialog = false },
            title = { Text(stringResource(R.string.backup_model_config_warning_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.backup_model_config_warning_contains))
                    Text(stringResource(R.string.backup_model_config_warning_api_key))
                    Text(stringResource(R.string.backup_model_config_warning_tips))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showExportKeysConfirmDialog = false
                        exportOwner = owner.toList()
                        exportFileLauncher.launch("api_keys.txt")
                    }
                ) {
                    Text(stringResource(R.string.export_keys))
                }
            },
            dismissButton = {
                TextButton(onClick = { showExportKeysConfirmDialog = false }) {
                    Text(stringResource(R.string.cancel_action))
                }
            }
        )
    }

    if (showAddKeyDialog || editingKey != null) {
        ApiKeyEditDialog(
            keyInfo = editingKey,
            pool = apiKeyPool,
            enabled = canEdit,
            onDismiss = { showAddKeyDialog = false; editingKey = null },
            onSave = { keyInfo ->
                if (editingKey == null) { // Add new key
                    apiKeyPool = apiKeyPool + keyInfo
                } else { // Update existing key
                    apiKeyPool = apiKeyPool.map { if (it.id == keyInfo.id) keyInfo else it }
                }
                saveChanges()
                showAddKeyDialog = false
                editingKey = null
            }
        )
    }
}

private const val KEYS_PER_PAGE = 8

internal fun keyPageCount(size: Int): Int =
    if (size <= 0) 0 else 1 + (size - 1) / KEYS_PER_PAGE

internal fun keyPageIndices(size: Int, requested: Int): IntRange {
    if (size <= 0) return IntRange.EMPTY
    val first = requested.coerceIn(0, keyPageCount(size) - 1) * KEYS_PER_PAGE
    return first until (first + minOf(KEYS_PER_PAGE, size - first))
}

@Composable
private fun statusLabel(status: ApiKeyAvailabilityStatus): String = stringResource(
    when (status) {
        ApiKeyAvailabilityStatus.AVAILABLE -> R.string.assistant_ws_pool_available
        ApiKeyAvailabilityStatus.UNAVAILABLE -> R.string.assistant_ws_pool_failed
        ApiKeyAvailabilityStatus.UNTESTED -> R.string.assistant_ws_pool_unknown
    }
)

@Composable
private fun keyLabel(entry: ApiKeyInfo, index: Int): String {
    // Legacy generated names may contain the entire secret for short keys.
    val label = stringResource(R.string.assistant_ws_pool_entry, index + 1)
    return if (entry.key.length > 8) "$label · ••••${entry.key.takeLast(4)}" else label
}

@Composable
private fun KeyPoolBrowser(
    pool: List<ApiKeyInfo>,
    enabled: Boolean,
    onEdit: (ApiKeyInfo) -> Unit,
    onDelete: (ApiKeyInfo) -> Unit,
) {
    val settingsColors = LocalKiyoriSettingsColors.current
    val filters = listOf(
        null,
        ApiKeyAvailabilityStatus.UNAVAILABLE,
        ApiKeyAvailabilityStatus.UNTESTED,
        ApiKeyAvailabilityStatus.AVAILABLE,
    )
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var requested by rememberSaveable { mutableIntStateOf(0) }
    val counts = remember(pool) { pool.groupingBy { it.availabilityStatus }.eachCount() }
    val indices = remember(pool, selected) {
        val status = filters[selected]
        pool.indices.filter { status == null || pool[it].availabilityStatus == status }
    }
    val pages = keyPageCount(indices.size)
    val page = requested.coerceIn(0, (pages - 1).coerceAtLeast(0))
    LaunchedEffect(pages) { if (requested >= pages) requested = (pages - 1).coerceAtLeast(0) }
    AssistantSections(
        titles = filters.map { status ->
            if (status == null) {
                "${stringResource(R.string.assistant_ws_all)} · ${pool.size}"
            } else {
                "${statusLabel(status)} · ${counts[status] ?: 0}"
            }
        },
        selected = selected,
    ) {
        selected = it
        requested = 0
    }
    Spacer(Modifier.height(8.dp))
    if (indices.isEmpty()) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = KiyoriUiShapes.control,
            color = settingsColors.pageBackground,
            border = BorderStroke(0.6.dp, settingsColors.divider),
        ) {
            Text(
                text = stringResource(R.string.assistant_ws_pool_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = settingsColors.secondaryText,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp),
            )
        }
    } else {
        val pageRange = keyPageIndices(indices.size, page)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = KiyoriUiShapes.control,
            color = settingsColors.pageBackground,
            border = BorderStroke(0.6.dp, settingsColors.divider),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                pageRange.forEachIndexed { offset, i ->
                    val index = indices[i]
                    val entry = pool[index]
                    key(entry.id) {
                        ApiKeyItem(entry, index, enabled, onEdit, onDelete)
                    }
                    if (offset != pageRange.count() - 1) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 14.dp),
                            color = settingsColors.divider,
                            thickness = 0.6.dp,
                        )
                    }
                }
            }
        }
    }
    if (pages > 1) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(onClick = { requested = page - 1 }, enabled = page > 0) {
                Text(stringResource(R.string.assistant_ws_pool_prev))
            }
            Text(
                stringResource(R.string.assistant_ws_pool_page, page + 1, pages),
                style = MaterialTheme.typography.labelMedium,
                color = settingsColors.secondaryText,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            TextButton(onClick = { requested = page + 1 }, enabled = page + 1 < pages) {
                Text(stringResource(R.string.assistant_ws_pool_next))
            }
        }
    }
}

@Composable
private fun ApiKeyItem(
    keyInfo: ApiKeyInfo,
    index: Int,
    enabled: Boolean,
    onEdit: (ApiKeyInfo) -> Unit,
    onDelete: (ApiKeyInfo) -> Unit
) {
    val statusTone = when (keyInfo.availabilityStatus) {
        ApiKeyAvailabilityStatus.AVAILABLE -> KiyoriSemanticTone.GREEN
        ApiKeyAvailabilityStatus.UNAVAILABLE -> KiyoriSemanticTone.RED
        ApiKeyAvailabilityStatus.UNTESTED -> null
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Default.Key,
            contentDescription = null,
            tint = kiyoriIconColor(Icons.Default.Key),
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = keyLabel(keyInfo, index),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        AssistantStatusPill(
            text = statusLabel(keyInfo.availabilityStatus),
            tone = statusTone,
            showDot = keyInfo.availabilityStatus != ApiKeyAvailabilityStatus.UNTESTED,
        )
        IconButton(
            enabled = enabled,
            onClick = { onEdit(keyInfo) },
            modifier = Modifier.size(44.dp)
        ) {
            Icon(
                Icons.Outlined.Edit,
                contentDescription = "${stringResource(R.string.edit_api_key)} · ${keyLabel(keyInfo, index)}",
                tint = kiyoriIconColor(Icons.Outlined.Edit),
                modifier = Modifier.size(18.dp)
            )
        }
        IconButton(
            enabled = enabled,
            onClick = { onDelete(keyInfo) },
            modifier = Modifier.size(44.dp)
        ) {
            Icon(
                Icons.Outlined.Delete,
                contentDescription = "${stringResource(R.string.delete_api_key)} · ${keyLabel(keyInfo, index)}",
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ApiKeyEditDialog(
    keyInfo: ApiKeyInfo?,
    pool: List<ApiKeyInfo>,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onSave: (ApiKeyInfo) -> Unit
) {
    var key by remember { mutableStateOf(keyInfo?.key ?: "") }
    var revealKey by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) revealKey = false
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val isNew = keyInfo == null
    val candidate = key.trim()
    val duplicate = pool.any { it.id != keyInfo?.id && it.key == candidate }
    val hasWhitespace = candidate.any(Char::isWhitespace)
    val position = if (isNew) pool.size else pool.indexOfFirst { it.id == keyInfo?.id }
    val label = stringResource(R.string.assistant_ws_pool_entry, position + 1)

    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) stringResource(R.string.add_api_key) else stringResource(R.string.edit_api_key)) },
        text = {
            KiyoriOutlinedTextField(
                value = key,
                onValueChange = {
                    key = it
                    if (it.isEmpty()) revealKey = false
                },
                label = { Text(stringResource(R.string.api_key)) },
                isError = duplicate || hasWhitespace,
                supportingText = when {
                    duplicate -> ({ Text(stringResource(R.string.assistant_ws_pool_duplicate)) })
                    hasWhitespace -> ({ Text(stringResource(R.string.assistant_ws_pool_whitespace)) })
                    else -> null
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = apiKeyVisualTransformation(revealKey),
                trailingIcon = {
                    if (key.isNotEmpty()) {
                        IconButton(onClick = { revealKey = !revealKey }) {
                            Icon(
                                imageVector = if (revealKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = stringResource(if (revealKey) R.string.hide_api_key else R.string.show_api_key),
                            )
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    val updated = keyInfo?.copy(
                        name = label,
                        key = candidate,
                        availabilityStatus = ApiKeyAvailabilityStatus.UNTESTED,
                    ) ?: ApiKeyInfo(
                        id = UUID.randomUUID().toString(),
                        name = label,
                        key = candidate,
                        isEnabled = true,
                    )
                    onSave(updated)
                },
                enabled = enabled && position >= 0 && !duplicate && candidate.isNotEmpty() &&
                    candidate != keyInfo?.key && !hasWhitespace
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel_action))
            }
        }
    )
}
