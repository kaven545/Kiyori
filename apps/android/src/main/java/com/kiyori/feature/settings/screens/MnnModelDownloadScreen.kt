package com.kiyori.feature.settings.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.mnn.DownloadState
import com.ai.assistance.operit.data.mnn.MnnModel
import com.ai.assistance.operit.data.mnn.MnnModelDownloadManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.settings.components.AssistantNoMatches
import com.kiyori.feature.settings.components.AssistantSearch
import com.kiyori.feature.settings.components.AssistantSections
import com.kiyori.feature.settings.components.AssistantStatusPill
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.kiyoriIconColor
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import kotlinx.coroutines.launch

private const val MNN_MODEL_DOWNLOAD_LOG_TAG = "MnnModelDownloadScreen"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MnnModelDownloadScreen(
    onBackPressed: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val downloadManager = remember { MnnModelDownloadManager.getInstance(context) }
    val deleteModelDoneMessage = stringResource(R.string.mnn_delete_model_done)
    val deleteModelFailedMessage = stringResource(R.string.mnn_delete_model_failed)
    
    var modelList by remember { mutableStateOf<List<MnnModel>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showDeleteDialog by remember { mutableStateOf<String?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    
    var order by rememberSaveable { mutableIntStateOf(0) }
    val resultsState = rememberLazyListState()
    val filteredModels = remember(modelList, searchQuery, order) {
        val query = searchQuery.trim()
        val results = modelList.filter { model ->
            model.modelName.contains(query, ignoreCase = true) ||
                model.description.contains(query, ignoreCase = true) ||
                model.tags.any { it.contains(query, ignoreCase = true) }
        }
        when (order) {
            1 -> results.sortedBy { it.size_gb }
            2 -> results.sortedByDescending { it.size_gb }
            else -> results
        }
    }

    // 加载模型列表
    val loadFailedMessage = stringResource(R.string.mnn_load_failed)
    suspend fun refreshModels() {
        isLoading = true
        errorMessage = null
        downloadManager.fetchModelList().fold(
            onSuccess = { models -> modelList = models },
            onFailure = { error ->
                AppLogger.e(MNN_MODEL_DOWNLOAD_LOG_TAG, "Failed to load MNN model list", error)
                errorMessage = error.message?.takeIf { it.isNotBlank() } ?: loadFailedMessage
            },
        )
        isLoading = false
    }

    LaunchedEffect(Unit) {
        refreshModels()
    }
    
    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.mnn_model_download),
        onBack = onBackPressed,
        snackbarHostState = snackbarHostState,
        headerAction = {
            KiyoriTopBarIconButton(
                onClick = {
                    if (!isLoading) {
                        scope.launch { refreshModels() }
                    }
                },
                enabled = !isLoading,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = stringResource(R.string.mnn_refresh_models),
                )
            }
        },
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            when {
                isLoading -> {
                    // 加载中
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(stringResource(R.string.mnn_loading_models))
                    }
                }
                errorMessage != null -> {
                    // 加载失败
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        KiyoriStateMessage(
                            title = stringResource(R.string.mnn_load_failed),
                            description = errorMessage ?: loadFailedMessage,
                            icon = Icons.Outlined.ErrorOutline,
                            iconTint = MaterialTheme.colorScheme.error,
                            iconContainerColor = MaterialTheme.colorScheme.errorContainer,
                            action = {
                                FilledTonalButton(
                                    onClick = { scope.launch { refreshModels() } },
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.mnn_retry))
                                }
                            },
                        )
                    }
                }
                modelList.isEmpty() -> {
                    // 模型列表为空
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        KiyoriStateMessage(
                            title = stringResource(R.string.mnn_no_models_downloaded),
                            icon = Icons.Outlined.CloudOff,
                            iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                            iconContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            action = {
                                FilledTonalButton(
                                    onClick = { scope.launch { refreshModels() } },
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.mnn_refresh_models))
                                }
                            },
                        )
                    }
                }
                else -> {
                    // 显示模型列表
                    Column(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = resultsState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            item(key = "directory-controls") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AssistantSearch(searchQuery, stringResource(R.string.mnn_search_models)) {
                                        searchQuery = it
                                    }
                                    AssistantSections(
                                        titles = listOf(
                                            stringResource(R.string.assistant_ws_original),
                                            stringResource(R.string.assistant_ws_small),
                                            stringResource(R.string.assistant_ws_large),
                                        ),
                                        selected = order,
                                    ) { order = it }
                                    Text(
                                        stringResource(R.string.assistant_ws_matches, filteredModels.size, modelList.size),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (filteredModels.isEmpty()) {
                                item { AssistantNoMatches { searchQuery = "" } }
                            } else {
                                items(filteredModels, key = { "model:" + it.modelName }) { model ->
                                    ModelCard(
                                        model = model,
                                        downloadManager = downloadManager,
                                        onDelete = { showDeleteDialog = it }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    
    // 删除确认对话框
    showDeleteDialog?.let { modelName ->
        KiyoriAlertDialog(
            onDismissRequest = { showDeleteDialog = null },
            title = { Text(stringResource(R.string.mnn_delete_model)) },
            text = { Text(stringResource(R.string.mnn_confirm_delete)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            val deleted = downloadManager.deleteModel(modelName)
                            showDeleteDialog = null
                            snackbarHostState.showSnackbar(
                                if (deleted) deleteModelDoneMessage else deleteModelFailedMessage
                            )
                        }
                    }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun ModelCard(
    model: MnnModel,
    downloadManager: MnnModelDownloadManager,
    onDelete: (String) -> Unit
) {
    val settingsColors = LocalKiyoriSettingsColors.current
    val scope = rememberCoroutineScope()
    val downloadState by downloadManager.getDownloadState(model.modelName).collectAsState()

    // 根据下载状态判断是否允许删除
    val canDelete = when (downloadState) {
        is DownloadState.Completed, is DownloadState.Failed, is DownloadState.Paused -> true
        is DownloadState.Idle -> downloadManager.isModelDownloaded(model.modelName)
        else -> false // Downloading, Connecting
    }
    
    // 优先使用ModelScope源
    val downloadUrl = model.sources["ModelScope"] 
        ?: model.sources["HuggingFace"] 
        ?: model.sources.values.firstOrNull()
        ?: ""
    
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = settingsColors.cardBackground,
        border = BorderStroke(0.6.dp, settingsColors.divider),
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            // 名称和标签分层，窄屏/大字时标签不挤占模型身份。
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = model.modelName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = settingsColors.primaryText,
                        modifier = Modifier.weight(1f),
                    )
                    AssistantStatusPill(
                        text = stringResource(R.string.mnn_model_size, model.size_gb),
                        tone = KiyoriSemanticTone.BLUE,
                    )
                }

                if (model.tags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        model.tags.take(4).forEach { tag ->
                            Surface(
                                shape = KiyoriUiShapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Text(
                                    text = tag,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = settingsColors.secondaryText,
                                )
                            }
                        }
                    }
                }
            }

            if (model.description.isNotEmpty()) {
                var expanded by rememberSaveable(model.modelName) { mutableStateOf(false) }
                var canExpand by remember(model.description) { mutableStateOf(false) }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = model.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = settingsColors.secondaryText,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    onTextLayout = { if (!expanded) canExpand = it.hasVisualOverflow },
                    overflow = TextOverflow.Ellipsis
                )
                if (expanded || canExpand) {
                    TextButton(
                        onClick = { expanded = !expanded },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                    ) {
                        Text(stringResource(if (expanded) R.string.collapse else R.string.model_config_expand))
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(8.dp))
            
            // 下载进度和按钮
            when (downloadState) {
                is DownloadState.Idle, is DownloadState.Completed -> {
                    if (downloadManager.isModelDownloaded(model.modelName)) {
                        // 已下载，显示删除按钮
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = kiyoriIconColor(Icons.Default.CheckCircle),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.mnn_download_complete),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            
                            IconButton(
                                onClick = { onDelete(model.modelName) },
                                modifier = Modifier.size(48.dp),
                                enabled = canDelete
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Delete,
                                    contentDescription = stringResource(R.string.mnn_delete_model),
                                    tint = if (canDelete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    } else {
                        // 未下载，显示下载按钮
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        downloadManager.downloadModel(model.modelName, downloadUrl)
                                    }
                                },
                                modifier = Modifier.heightIn(min = 40.dp),
                                enabled = downloadUrl.isNotEmpty(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    stringResource(R.string.mnn_start_download),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }

                is DownloadState.Connecting -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.mnn_connecting),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                
                is DownloadState.Downloading -> {
                    val state = downloadState as DownloadState.Downloading
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // 进度条
                        LinearProgressIndicator(
                            progress = { state.progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(KiyoriUiShapes.pill)
                        )
                        
                        Spacer(modifier = Modifier.height(6.dp))
                        
                        // 进度信息
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                // 如果有多个文件，显示当前文件进度
                                if (state.totalFiles > 1) {
                                    Text(
                                        text = "${state.currentFileIndex}/${state.totalFiles} · ${state.currentFile}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "${(state.progress * 100).toInt()}% · ${downloadManager.formatFileSize(state.downloadedBytes)} / ${downloadManager.formatFileSize(state.totalBytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1
                                )
                                Text(
                                    text = state.speed,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            
                            IconButton(
                                onClick = { downloadManager.pauseDownload(model.modelName) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Pause,
                                    contentDescription = stringResource(R.string.mnn_pause_download),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
                
                is DownloadState.Paused -> {
                    val state = downloadState as DownloadState.Paused
                    Column(modifier = Modifier.fillMaxWidth()) {
                        LinearProgressIndicator(
                            progress = { state.progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(KiyoriUiShapes.pill)
                        )
                        
                        Spacer(modifier = Modifier.height(6.dp))
                        
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.mnn_download_progress,
                                    (state.progress * 100).toInt()
                                ),
                                style = MaterialTheme.typography.bodySmall
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                // 继续下载按钮
                                Button(
                                    onClick = {
                                        scope.launch {
                                            downloadManager.downloadModel(model.modelName, downloadUrl)
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 40.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(
                                        Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        stringResource(R.string.mnn_resume_download),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }

                                // 删除按钮
                                IconButton(
                                    onClick = { onDelete(model.modelName) },
                                    modifier = Modifier.size(48.dp),
                                    enabled = canDelete
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Delete,
                                        contentDescription = stringResource(R.string.mnn_delete_model),
                                        tint = if (canDelete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                
                is DownloadState.Failed -> {
                    val state = downloadState as DownloadState.Failed
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.mnn_download_failed, state.error),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            
                            Spacer(modifier = Modifier.width(8.dp))
                            
                            Button(
                                onClick = {
                                    scope.launch {
                                        downloadManager.downloadModel(model.modelName, downloadUrl)
                                    }
                                },
                                modifier = Modifier.heightIn(min = 40.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    stringResource(R.string.mnn_retry),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
