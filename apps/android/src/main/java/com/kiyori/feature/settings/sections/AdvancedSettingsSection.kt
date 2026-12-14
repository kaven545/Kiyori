package com.kiyori.feature.settings.sections

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.data.model.ApiKeyAvailabilityStatus
import com.ai.assistance.operit.data.model.ApiKeyInfo
import com.ai.assistance.operit.data.model.ModelConfigData
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.settings.ModelConfigSaveCoordinator
import com.kiyori.feature.settings.RegisterModelConfigSaveAction
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.api.chat.llmprovider.ApiKeyPoolAvailabilityTester
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.kiyoriIconColor
import com.kiyori.ui.components.settings.SettingsTextField
import java.util.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@OptIn(kotlinx.coroutines.FlowPreview::class)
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
    var requestLimitPerMinuteInput by
        remember(config.id) {
            mutableStateOf(
                config.requestLimitPerMinute
                    .takeIf { it > 0 }
                    ?.toString()
                    .orEmpty()
            )
        }
    var maxConcurrentRequestsInput by
        remember(config.id) {
            mutableStateOf(
                config.maxConcurrentRequests
                    .takeIf { it > 0 }
                    ?.toString()
                    .orEmpty()
            )
        }

    var showAddKeyDialog by remember { mutableStateOf(false) }
    var editingKey by remember { mutableStateOf<ApiKeyInfo?>(null) }
    var showClearPoolConfirmDialog by remember { mutableStateOf(false) }
    var showExportKeysConfirmDialog by remember { mutableStateOf(false) }

    val keyTestState by keyAvailabilityTester.state.collectAsState()
    val keyPoolSaveMutex = remember(config.id) { Mutex() }
    val requestQueueSaveMutex = remember(config.id) { Mutex() }

    data class ApiKeyPoolSaveState(
        val useMultipleApiKeys: Boolean,
        val apiKeyPool: List<ApiKeyInfo>
    )

    fun buildApiKeyPoolSaveState() =
        ApiKeyPoolSaveState(
            useMultipleApiKeys = useApiKeyPool,
            apiKeyPool = apiKeyPool
        )

    suspend fun persistCurrentApiKeyPool() {
        keyPoolSaveMutex.withLock {
            val latest = configManager.getModelConfig(config.id) ?: latestConfig
            if (latest.apiProviderTypeId != keyPoolProviderId) {
                // Provider switch in another section clears the stored pool. Never write this
                // section's stale local keys back into the new provider's config.
                keyPoolProviderId = latest.apiProviderTypeId
                useApiKeyPool = latest.useMultipleApiKeys
                apiKeyPool = latest.apiKeyPool
                return@withLock
            }
            val state = buildApiKeyPoolSaveState()
            configManager.updateApiKeyPoolSettings(
                configId = config.id,
                useMultipleApiKeys = state.useMultipleApiKeys,
                apiKeyPool = state.apiKeyPool
            )
            EnhancedAIService.refreshAllServices(configManager.appContext)
        }
    }

    fun saveChanges() {
        scope.launch {
            try {
                keyAvailabilityTester.pauseAndJoin()
                persistCurrentApiKeyPool()
                showNotification(localizedResources.getString(R.string.advanced_settings_saved))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e("AdvancedSettingsSection", "保存 API Key 池失败", e)
                showNotification(localizedResources.getString(R.string.save_failed))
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
            persistCurrentApiKeyPool()
        }
        if (showSuccess) {
            showNotification(localizedResources.getString(R.string.advanced_settings_saved))
        }
    }

    data class RequestQueueControlState(
        val requestLimitPerMinute: Int,
        val maxConcurrentRequests: Int
    )

    fun buildRequestQueueControlState() =
        RequestQueueControlState(
            requestLimitPerMinute = requestLimitPerMinuteInput.toIntOrNull()?.coerceAtLeast(0) ?: 0,
            maxConcurrentRequests = maxConcurrentRequestsInput.toIntOrNull()?.coerceAtLeast(0) ?: 0
        )

    suspend fun persistCurrentRequestQueueControlState() {
        requestQueueSaveMutex.withLock {
            val state = buildRequestQueueControlState()
            val current = latestConfig
            if (
                state.requestLimitPerMinute == current.requestLimitPerMinute &&
                    state.maxConcurrentRequests == current.maxConcurrentRequests
            ) {
                return@withLock
            }
            configManager.updateRequestQueueSettings(
                configId = current.id,
                requestLimitPerMinute = state.requestLimitPerMinute,
                maxConcurrentRequests = state.maxConcurrentRequests
            )
            EnhancedAIService.refreshAllServices(configManager.appContext)
        }
    }

    RegisterModelConfigSaveAction(
        coordinator = saveCoordinator,
        key = "request-queue:${config.id}"
    ) { persistCurrentRequestQueueControlState() }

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
    LaunchedEffect(config.id, config.requestLimitPerMinute) {
        if ((requestLimitPerMinuteInput.toIntOrNull() ?: 0) != config.requestLimitPerMinute) {
            requestLimitPerMinuteInput =
                config.requestLimitPerMinute.takeIf { it > 0 }?.toString().orEmpty()
        }
    }
    LaunchedEffect(config.id, config.maxConcurrentRequests) {
        if ((maxConcurrentRequestsInput.toIntOrNull() ?: 0) != config.maxConcurrentRequests) {
            maxConcurrentRequestsInput =
                config.maxConcurrentRequests.takeIf { it > 0 }?.toString().orEmpty()
        }
    }

    LaunchedEffect(config.id) {
        snapshotFlow {
            buildRequestQueueControlState()
        }
            .drop(1)
            .debounce(700)
            .distinctUntilChanged()
            .collect {
                try {
                    persistCurrentRequestQueueControlState()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    showNotification(localizedResources.getString(R.string.save_failed) + ": " + (e.message ?: ""))
                }
            }
    }

    fun exportKeyPoolToUri(uri: Uri) {
        scope.launch {
            try {
                val content = apiKeyPool.joinToString("\n") { it.key }
                context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                    outputStream.write(content.toByteArray())
                } ?: throw IllegalStateException("openOutputStream returned null")

                showNotification(localizedResources.getString(R.string.exported_keys_count, apiKeyPool.size))
            } catch (e: Exception) {
                showNotification(localizedResources.getString(R.string.export_keys_failed) + ": ${e.message}")
            }
        }
    }

    // 文件选择器
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        result.data?.data?.let { uri ->
            scope.launch {
                try {
                    val inputStream = context.contentResolver.openInputStream(uri)
                    val content = inputStream?.bufferedReader()?.use { it.readText() } ?: ""

                    val keys = content.lines()
                        .map { it.trim() }
                        .filter { it.isNotBlank() }

                    if (keys.isEmpty()) {
                        showNotification(localizedResources.getString(R.string.no_valid_keys_found))
                        return@launch
                    }

                    val newKeys = keys.mapIndexed { _, key ->
                        ApiKeyInfo(
                            id = UUID.randomUUID().toString(),
                            name = localizedResources.getString(R.string.advanced_import_key, key.takeLast(4)),
                            key = key,
                            isEnabled = true
                        )
                    }

                    apiKeyPool = apiKeyPool + newKeys
                    saveChanges()
                    showNotification(localizedResources.getString(R.string.imported_keys_count, keys.size))
                } catch (e: Exception) {
                    showNotification(localizedResources.getString(R.string.batch_import_failed) + ": ${e.message}")
                }
            }
        }
    }

    val exportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            exportKeyPoolToUri(uri)
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = KiyoriUiShapes.control,
        colors = CardDefaults.cardColors(containerColor = kiyoriSurfaceColors().card),
        elevation = CardDefaults.cardElevation(defaultElevation = KiyoriSurfaceTokens.flatElevation)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 8.dp)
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
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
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
                                value = requestLimitPerMinuteInput,
                                onValueChange = {
                                    requestLimitPerMinuteInput = it.filter { ch -> ch.isDigit() }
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
                                value = maxConcurrentRequestsInput,
                                onValueChange = {
                                    maxConcurrentRequestsInput = it.filter { ch -> ch.isDigit() }
                                },
                                placeholder = "0",
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                    imeAction = ImeAction.Done
                                )
                            )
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
                Switch(
                    checked = useApiKeyPool,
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

                    val maxEditableKeys = 20
                    val isLargeKeyPool = apiKeyPool.size > maxEditableKeys

                    if (apiKeyPool.isEmpty()) {
                        Text(
                            stringResource(R.string.api_key_pool_empty),
                            modifier = Modifier.padding(vertical = 8.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (isLargeKeyPool) {
                        Text(
                            text = stringResource(R.string.api_key_pool_keys_count, apiKeyPool.size),
                            modifier = Modifier.padding(vertical = 8.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = stringResource(R.string.api_key_pool_large_hint, maxEditableKeys),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column {
                            apiKeyPool.forEach { keyInfo ->
                                ApiKeyItem(
                                    keyInfo = keyInfo,
                                    onEdit = { editingKey = it },
                                    onDelete = { keyToDelete ->
                                        apiKeyPool = apiKeyPool.filter { it.id != keyToDelete.id }
                                        saveChanges()
                                    }
                                )
                            }
                        }
                    }

                    if (apiKeyPool.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))

                        Text(
                            text = stringResource(
                                R.string.api_key_pool_test_progress,
                                apiKeyPool.count { it.availabilityStatus == ApiKeyAvailabilityStatus.AVAILABLE },
                                apiKeyPool.count { it.availabilityStatus == ApiKeyAvailabilityStatus.UNAVAILABLE },
                                apiKeyPool.count { it.availabilityStatus == ApiKeyAvailabilityStatus.UNTESTED }
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (keyTestState.totalToTest > 0) {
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
                                enabled = !keyAvailabilityTester.isRunning(),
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
                                enabled = keyAvailabilityTester.isRunning(),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.api_key_pool_test_pause))
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        OutlinedButton(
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

                    if (!isLargeKeyPool) {
                        Button(
                            onClick = { editingKey = null; showAddKeyDialog = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.add_api_key))
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                                type = "text/*"
                                addCategory(Intent.CATEGORY_OPENABLE)
                            }
                            filePickerLauncher.launch(intent)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.batch_import_keys))
                    }

                    OutlinedButton(
                        onClick = {
                            showExportKeysConfirmDialog = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.export_keys))
                    }

                    if (apiKeyPool.isNotEmpty() && isLargeKeyPool) {
                        Spacer(modifier = Modifier.height(8.dp))

                        OutlinedButton(
                            onClick = { showClearPoolConfirmDialog = true },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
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

    if (showClearPoolConfirmDialog) {
        KiyoriAlertDialog(
            onDismissRequest = { showClearPoolConfirmDialog = false },
            title = { Text(stringResource(R.string.clear_api_key_pool)) },
            text = { Text(stringResource(R.string.clear_api_key_pool_confirm_message, apiKeyPool.size)) },
            confirmButton = {
                Button(
                    onClick = {
                        apiKeyPool = emptyList()
                        saveChanges()
                        showClearPoolConfirmDialog = false
                        showNotification(localizedResources.getString(R.string.api_key_pool_cleared))
                    }, colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = androidx.compose.material3.MaterialTheme.colorScheme.error, contentColor = androidx.compose.material3.MaterialTheme.colorScheme.onError)) {
                    Text(stringResource(R.string.confirm_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearPoolConfirmDialog = false }) {
                    Text(stringResource(R.string.cancel_action))
                }
            }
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

@Composable
private fun ApiKeyItem(
    keyInfo: ApiKeyInfo,
    onEdit: (ApiKeyInfo) -> Unit,
    onDelete: (ApiKeyInfo) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Key,
            contentDescription = null,
            tint = kiyoriIconColor(Icons.Default.Key),
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "${keyInfo.name} (...${keyInfo.key.takeLast(4)})",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector =
                when (keyInfo.availabilityStatus) {
                    ApiKeyAvailabilityStatus.AVAILABLE -> Icons.Default.CheckCircle
                    ApiKeyAvailabilityStatus.UNAVAILABLE -> Icons.Default.Cancel
                    ApiKeyAvailabilityStatus.UNTESTED -> Icons.AutoMirrored.Filled.HelpOutline
                },
            contentDescription = null,
            tint =
                when (keyInfo.availabilityStatus) {
                    ApiKeyAvailabilityStatus.AVAILABLE -> MaterialTheme.colorScheme.primary
                    ApiKeyAvailabilityStatus.UNAVAILABLE -> MaterialTheme.colorScheme.error
                    ApiKeyAvailabilityStatus.UNTESTED -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            modifier = Modifier.size(16.dp)
        )
        IconButton(
            onClick = { onEdit(keyInfo) },
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                Icons.Outlined.Edit,
                contentDescription = stringResource(R.string.edit_api_key), 
                tint = kiyoriIconColor(Icons.Outlined.Edit),
                modifier = Modifier.size(16.dp)
            )
        }
        IconButton(
            onClick = { onDelete(keyInfo) },
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                Icons.Outlined.Delete,
                contentDescription = stringResource(R.string.delete_api_key), 
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ApiKeyEditDialog(
    keyInfo: ApiKeyInfo?,
    onDismiss: () -> Unit,
    onSave: (ApiKeyInfo) -> Unit
) {
    var key by remember { mutableStateOf(keyInfo?.key ?: "") }
    val isNew = keyInfo == null

    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) stringResource(R.string.add_api_key) else stringResource(R.string.edit_api_key)) },
        text = {
            KiyoriOutlinedTextField(
                value = key,
                onValueChange = { key = it },
                label = { Text(stringResource(R.string.api_key)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalName = "API Key ${key.takeLast(4)}"
                    val newKeyInfo = keyInfo?.copy(name = finalName, key = key)
                        ?: ApiKeyInfo(id = UUID.randomUUID().toString(), name = finalName, key = key, isEnabled = true)
                    onSave(newKeyInfo)
                },
                enabled = key.isNotBlank()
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
