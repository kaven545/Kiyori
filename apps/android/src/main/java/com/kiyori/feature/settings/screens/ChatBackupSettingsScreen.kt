package com.kiyori.feature.settings.screens

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.data.backup.RawSnapshotBackupManager
import com.ai.assistance.operit.data.converter.ChatFormat
import com.ai.assistance.operit.data.converter.ExportFormat
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.data.model.MemorySpace
import com.ai.assistance.operit.ui.main.MainActivity
import com.kiyori.data.audit.ConversationAuditRepository
import com.kiyori.data.audit.ConversationAuditStorageSummary
import com.kiyori.data.backup.BackupDirectoryStats
import com.kiyori.data.backup.DataMaintenanceCoordinator
import com.kiyori.data.backup.MaintenanceState
import com.kiyori.data.backup.RoomDatabaseBackupManager
import com.kiyori.data.backup.RoomDatabaseBackupPreferences
import com.kiyori.data.backup.RoomDatabaseRestoreManager
import com.kiyori.data.backup.scanBackupDirectoryStats
import com.kiyori.platform.storage.KiyoriBackupPaths
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.data.repository.ChatImportResult
import com.kiyori.data.repository.MemoryRepository
import com.kiyori.feature.settings.components.CharacterCardOperation
import com.kiyori.feature.settings.components.ChatHistoryExportSelectionDialog
import com.kiyori.feature.settings.components.ChatHistoryOperation
import com.kiyori.feature.settings.components.DeleteConfirmationDialog
import com.kiyori.feature.settings.components.ExportFormatDialog
import com.kiyori.feature.settings.components.ImportFormatDialog
import com.kiyori.feature.settings.components.MemoryImportStrategyDialog
import com.kiyori.feature.settings.components.MemoryOperation
import com.kiyori.feature.settings.components.ModelConfigExportWarningDialog
import com.kiyori.feature.settings.components.ModelConfigOperation
import com.kiyori.feature.settings.components.ProfileSelectionDialog
import com.kiyori.feature.settings.screens.backup.BackupModulesTab
import com.kiyori.feature.settings.screens.backup.BackupOverviewTab
import com.kiyori.feature.settings.screens.backup.BackupSettingsTab
import com.kiyori.feature.settings.screens.backup.BackupSettingsTabBar
import com.kiyori.feature.settings.screens.backup.BackupSystemTab
import com.kiyori.feature.settings.screens.backup.deleteAllChatHistories
import com.kiyori.feature.settings.screens.backup.exportMemoriesToBackupFile
import com.kiyori.feature.settings.screens.backup.exportModelConfigsToBackupFile
import com.kiyori.feature.settings.screens.backup.importMemoriesFromUri
import com.kiyori.feature.settings.screens.backup.loadMemoryStats
import com.kiyori.feature.settings.screens.backup.readTextFromUri
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import java.io.File
import kotlin.system.exitProcess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class RoomDatabaseBackupOperation {
    IDLE,
    BACKING_UP,
    SUCCESS,
    FAILED,
}

enum class RoomDatabaseRestoreOperation {
    IDLE,
    RESTORING,
    SUCCESS,
    FAILED,
}

enum class RawSnapshotOperation {
    IDLE,
    BACKING_UP,
    BACKUP_SUCCESS,
    RESTORING,
    RESTORE_SUCCESS,
    FAILED,
}

internal class ChatImportOutcome(
    val result: ChatImportResult,
    val summary: ConversationAuditStorageSummary?,
) {
    val operation = if (result.total > 0) ChatHistoryOperation.IMPORTED else ChatHistoryOperation.FAILED
}

internal suspend fun importChatsAndRefreshSummary(
    importChats: suspend () -> ChatImportResult,
    refresh: suspend () -> ConversationAuditStorageSummary,
): ChatImportOutcome {
    currentCoroutineContext().ensureActive()
    val result = importChats()
    currentCoroutineContext().ensureActive()
    // 仓储已返回提交计数，统计读取失败不能撤销该回执或诱导用户再次导入。
    val summary = try {
        refresh()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
    currentCoroutineContext().ensureActive()
    return ChatImportOutcome(result, summary)
}

@Composable
fun ChatBackupSettingsScreen(onBackPressed: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val feedback = rememberKiyoriSnackbarFeedback()

    val chatHistoryManager = remember { ChatHistoryManager.getInstance(context) }
    val conversationAuditRepository = remember { ConversationAuditRepository.from(context) }
    val userPreferencesManager = remember { UserPreferencesManager.getInstance(context) }
    val characterCardManager = remember { CharacterCardManager.getInstance(context) }
    val modelConfigManager = remember { ModelConfigManager(context) }
    val roomDbBackupPreferences = remember { RoomDatabaseBackupPreferences.getInstance(context) }

    val activeProfileId by userPreferencesManager.activeMemorySpaceIdFlow.collectAsState(initial = "default")
    var memoryRepo by remember { mutableStateOf<MemoryRepository?>(null) }

    var selectedTab by rememberSaveable { mutableStateOf(BackupSettingsTab.OVERVIEW) }

    var totalChatCount by remember { mutableIntStateOf(0) }
    var chatHistories by remember { mutableStateOf<List<ChatHistory>>(emptyList()) }
    var conversationAuditStorageSummary by remember { mutableStateOf<ConversationAuditStorageSummary?>(null) }
    var totalCharacterCardCount by remember { mutableIntStateOf(0) }
    var totalMemoryCount by remember { mutableIntStateOf(0) }
    var totalMemoryLinkCount by remember { mutableIntStateOf(0) }
    var totalModelConfigCount by remember { mutableIntStateOf(0) }

    var operationState by remember { mutableStateOf(ChatHistoryOperation.IDLE) }
    var operationMessage by remember { mutableStateOf("") }
    var isLongTextExport by remember { mutableStateOf(false) }
    var longTextExportProgress by remember { mutableFloatStateOf(0f) }
    var longTextExportProcessedCharacters by remember { mutableLongStateOf(0L) }
    var longTextExportTotalCharacters by remember { mutableLongStateOf(0L) }

    var characterCardOperationState by remember { mutableStateOf(CharacterCardOperation.IDLE) }
    var characterCardOperationMessage by remember { mutableStateOf("") }
    var memoryOperationState by remember { mutableStateOf(MemoryOperation.IDLE) }
    var memoryOperationMessage by remember { mutableStateOf("") }
    var modelConfigOperationState by remember { mutableStateOf(ModelConfigOperation.IDLE) }
    var modelConfigOperationMessage by remember { mutableStateOf("") }
    var roomDbBackupOperationState by remember { mutableStateOf(RoomDatabaseBackupOperation.IDLE) }
    var roomDbBackupOperationMessage by remember { mutableStateOf("") }
    var roomDbRestoreOperationState by remember { mutableStateOf(RoomDatabaseRestoreOperation.IDLE) }
    var roomDbRestoreOperationMessage by remember { mutableStateOf("") }
    var rawSnapshotOperationState by remember { mutableStateOf(RawSnapshotOperation.IDLE) }
    var rawSnapshotOperationMessage by remember { mutableStateOf("") }

    var directoryStats by remember { mutableStateOf(BackupDirectoryStats()) }
    var isScanning by remember { mutableStateOf(false) }

    var pendingRawSnapshotRestoreUri by remember { mutableStateOf<Uri?>(null) }
    var showRawSnapshotExportConfirmDialog by remember { mutableStateOf(false) }
    var rawSnapshotIncludeModelCredentials by remember { mutableStateOf(false) }
    var showRawSnapshotRestoreConfirmDialog by remember { mutableStateOf(false) }
    var showRawSnapshotRestoreRestartDialog by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var showMemoryImportStrategyDialog by remember { mutableStateOf(false) }
    var pendingMemoryImportUri by remember { mutableStateOf<Uri?>(null) }
    var pendingRoomDbRestoreUri by remember { mutableStateOf<Uri?>(null) }
    var pendingRoomDbRestoreFile by remember { mutableStateOf<File?>(null) }
    var showRoomDbRestoreConfirmDialog by remember { mutableStateOf(false) }
    var showRoomDbRestoreRestartDialog by remember { mutableStateOf(false) }
    var showModelConfigExportConfirmDialog by remember { mutableStateOf(false) }
    var showModelConfigExportWarning by remember { mutableStateOf(false) }
    var exportedModelConfigPath by remember { mutableStateOf("") }

    // DB-04: 由全局维护协调器状态驱动强制重启与异常恢复对话框，避免配置变更/重建界面后用户被困。
    val maintenanceState by DataMaintenanceCoordinator.state.collectAsState()
    val maintenanceReason by DataMaintenanceCoordinator.maintenanceReason.collectAsState()

    val isRoomDbDailyBackupEnabled by roomDbBackupPreferences.enableDailyBackupFlow.collectAsState(initial = null)
    var isSavingDailyBackup by remember { mutableStateOf(false) }
    var isSavingMaxBackupCount by remember { mutableStateOf(false) }
    var dailyBackupError by remember { mutableStateOf<String?>(null) }
    val roomDbLastSuccessTime by roomDbBackupPreferences.lastSuccessTimeFlow.collectAsState(initial = 0L)
    val roomDbLastError by roomDbBackupPreferences.lastErrorFlow.collectAsState(initial = "")
    // DB-07: 未加载完成前保持 null，禁止按钮在默认值上误减并触发旧备份裁剪。
    val roomDbMaxBackupCount by roomDbBackupPreferences.maxBackupCountFlow.collectAsState(initial = null)

    val profileIds by userPreferencesManager.memorySpaceListFlow.collectAsState(initial = listOf("default"))
    var allProfiles by remember { mutableStateOf<List<MemorySpace>>(emptyList()) }
    var selectedExportProfileId by remember { mutableStateOf(activeProfileId) }
    var selectedImportProfileId by remember { mutableStateOf(activeProfileId) }
    var showExportProfileDialog by remember { mutableStateOf(false) }
    var showImportProfileDialog by remember { mutableStateOf(false) }

    var showChatExportSelectionDialog by remember { mutableStateOf(false) }
    var selectedExportChatIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showExportFormatDialog by remember { mutableStateOf(false) }
    var selectedExportFormat by remember { mutableStateOf(ExportFormat.JSON) }

    var showImportFormatDialog by remember { mutableStateOf(false) }
    var selectedImportFormat by remember { mutableStateOf(ChatFormat.OPERIT) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }

    val isCriticalOperationRunning =
        roomDbBackupOperationState == RoomDatabaseBackupOperation.BACKING_UP ||
            roomDbRestoreOperationState == RoomDatabaseRestoreOperation.RESTORING ||
            rawSnapshotOperationState == RawSnapshotOperation.BACKING_UP ||
            rawSnapshotOperationState == RawSnapshotOperation.RESTORING

    // 关键数据库/整机恢复期间禁止返回，防止任务中断或产生半恢复状态。
    BackHandler(enabled = isCriticalOperationRunning) {}
    BackHandler(
        enabled =
            maintenanceState == MaintenanceState.RESTART_REQUIRED ||
                maintenanceState == MaintenanceState.RECOVERY_REQUIRED,
    ) {}

    val refreshDirectoryStats: () -> Unit = {
        scope.launch {
            isScanning = true
            try {
                directoryStats = scanBackupDirectoryStats(context)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                AppLogger.e("ChatBackupSettings", "Failed to scan backup directory", e)
            } finally {
                isScanning = false
            }
        }
    }

    LaunchedEffect(activeProfileId) {
        memoryRepo = MemoryRepository(context, activeProfileId)
        selectedExportProfileId = activeProfileId
        selectedImportProfileId = activeProfileId
    }

    LaunchedEffect(profileIds) {
        allProfiles =
            profileIds.mapNotNull { profileId ->
                try {
                    userPreferencesManager.getMemorySpaceFlow(profileId).first()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
    }

    LaunchedEffect(Unit) {
        chatHistoryManager.chatHistoriesFlow.collect { histories ->
            val primaryHistories = histories.filterNot { it.isSubagent }
            totalChatCount = primaryHistories.size
            chatHistories = primaryHistories
            selectedExportChatIds = selectedExportChatIds.intersect(primaryHistories.map { it.id }.toSet())
        }
    }

    LaunchedEffect(totalChatCount) {
        conversationAuditStorageSummary =
            try {
                conversationAuditRepository.getStorageSummary()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                AppLogger.e("ChatBackupSettings", "Failed to load audit storage summary", e)
                null
            }
    }

    LaunchedEffect(Unit) {
        characterCardManager.characterCardListFlow.collect { cardIds ->
            totalCharacterCardCount = cardIds.size
        }
    }

    LaunchedEffect(memoryRepo) {
        memoryRepo?.let { repo ->
            try {
                val (memCount, linkCount) = loadMemoryStats(repo)
                totalMemoryCount = memCount
                totalMemoryLinkCount = linkCount
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                AppLogger.e("ChatBackupSettings", "Failed to load memory stats", e)
            }
        }
    }

    LaunchedEffect(Unit) {
        modelConfigManager.configListFlow.collect { configList ->
            totalModelConfigCount = configList.size
        }
    }

    LaunchedEffect(Unit) {
        refreshDirectoryStats()
    }

    val characterCardFilePickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data?.data?.let { uri ->
                    scope.launch {
                        characterCardOperationState = CharacterCardOperation.IMPORTING
                        characterCardOperationMessage = ""
                        try {
                            val jsonContent = readTextFromUri(context, uri)
                            if (jsonContent != null) {
                                val importResult = characterCardManager.importAllCharacterCardsFromBackupContent(jsonContent)
                                if (importResult.total > 0) {
                                    characterCardOperationState = CharacterCardOperation.IMPORTED
                                    val skippedText =
                                        if (importResult.skipped > 0) {
                                            resources.getString(
                                                R.string.backup_character_cards_import_result_skipped,
                                                importResult.skipped,
                                            )
                                        } else {
                                            ""
                                        }
                                    characterCardOperationMessage =
                                        resources.getString(
                                            R.string.backup_character_cards_import_result_success,
                                            importResult.new,
                                            importResult.updated,
                                            skippedText,
                                        )
                                } else {
                                    characterCardOperationState = CharacterCardOperation.FAILED
                                    characterCardOperationMessage =
                                        resources.getString(R.string.backup_character_cards_import_result_failed)
                                }
                            } else {
                                characterCardOperationState = CharacterCardOperation.FAILED
                                characterCardOperationMessage =
                                    resources.getString(R.string.backup_import_failed_unreadable_file)
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (e: Exception) {
                            AppLogger.e("ChatBackupSettings", "Character card import failed", e)
                            characterCardOperationState = CharacterCardOperation.FAILED
                            characterCardOperationMessage =
                                resources.getString(
                                    R.string.backup_import_failed_with_reason,
                                    e.localizedMessage ?: e.toString(),
                                )
                        }
                    }
                }
            }
        }

    val chatFilePickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data?.data?.let { uri ->
                    pendingImportUri = uri
                    showImportFormatDialog = true
                }
            }
        }

    val roomDbRestoreFilePickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data?.data?.let { uri ->
                    pendingRoomDbRestoreUri = uri
                    pendingRoomDbRestoreFile = null
                    showRoomDbRestoreConfirmDialog = true
                }
            }
        }

    val rawSnapshotRestoreFilePickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data?.data?.let { uri ->
                    pendingRawSnapshotRestoreUri = uri
                    showRawSnapshotRestoreConfirmDialog = true
                }
            }
        }

    val memoryFilePickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data?.data?.let { uri ->
                    pendingMemoryImportUri = uri
                    showImportProfileDialog = true
                }
            }
        }

    val modelConfigFilePickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data?.data?.let { uri ->
                    scope.launch {
                        modelConfigOperationState = ModelConfigOperation.IMPORTING
                        try {
                            val jsonContent = readTextFromUri(context, uri)
                            if (jsonContent != null) {
                                val (newCount, updatedCount, skippedCount) =
                                    modelConfigManager.importConfigs(jsonContent)
                                try {
                                    EnhancedAIService.refreshAllServices(context)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (e: Exception) {
                                    AppLogger.e(
                                        "ChatBackupSettings",
                                        "Failed to refresh AI services after model config import",
                                        e,
                                    )
                                }
                                modelConfigOperationState = ModelConfigOperation.IMPORTED
                                val skippedText =
                                    if (skippedCount > 0) {
                                        resources.getString(
                                            R.string.backup_model_config_import_result_skipped,
                                            skippedCount,
                                        )
                                    } else {
                                        ""
                                    }
                                modelConfigOperationMessage =
                                    resources.getString(
                                        R.string.backup_model_config_import_result_success,
                                        newCount,
                                        updatedCount,
                                        skippedText,
                                    )
                            } else {
                                modelConfigOperationState = ModelConfigOperation.FAILED
                                modelConfigOperationMessage =
                                    resources.getString(R.string.backup_import_failed_unreadable_file)
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (e: Exception) {
                            AppLogger.e("ChatBackupSettings", "Model config import failed", e)
                            modelConfigOperationState = ModelConfigOperation.FAILED
                            modelConfigOperationMessage =
                                resources.getString(
                                    R.string.backup_import_failed_with_reason,
                                    e.localizedMessage ?: e.toString(),
                                )
                        }
                    }
                }
            }
        }

    val activeProfileName =
        allProfiles.find { it.id == activeProfileId }?.name
            ?: stringResource(R.string.default_profile_name)

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.screen_title_chat_backup_settings),
        onBack = { if (!isCriticalOperationRunning) onBackPressed() },
        snackbarHostState = feedback.hostState,
    ) { paddingValues ->
        Column(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
            BackupSettingsTabBar(
                selectedTab = selectedTab,
                onSelectTab = { selectedTab = it },
            )

            when (selectedTab) {
                BackupSettingsTab.OVERVIEW -> {
                    BackupOverviewTab(
                        totalChatCount = totalChatCount,
                        totalCharacterCardCount = totalCharacterCardCount,
                        totalMemoryCount = totalMemoryCount,
                        totalMemoryLinkCount = totalMemoryLinkCount,
                        totalModelConfigCount = totalModelConfigCount,
                        activeProfileName = activeProfileName,
                        directoryStats = directoryStats,
                        isScanning = isScanning,
                        conversationAuditStorageSummary = conversationAuditStorageSummary,
                        onRefreshDirectoryStats = refreshDirectoryStats,
                    )
                }

                BackupSettingsTab.MODULES -> {
                    BackupModulesTab(
                        totalChatCount = totalChatCount,
                        chatOperationState = operationState,
                        chatOperationMessage = operationMessage,
                        isLongTextExport = isLongTextExport,
                        longTextExportProgress = longTextExportProgress,
                        longTextExportProcessedCharacters = longTextExportProcessedCharacters,
                        longTextExportTotalCharacters = longTextExportTotalCharacters,
                        onExportChats = {
                            selectedExportChatIds = emptySet()
                            showChatExportSelectionDialog = true
                        },
                        onImportChats = {
                            val intent =
                                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                    type = "*/*"
                                    putExtra(
                                        Intent.EXTRA_MIME_TYPES,
                                        arrayOf(
                                            "application/zip",
                                            "application/octet-stream",
                                            "application/json",
                                            "text/markdown",
                                            "text/plain",
                                            "text/csv",
                                        ),
                                    )
                                }
                            chatFilePickerLauncher.launch(intent)
                        },
                        onDeleteChats = { showDeleteConfirmDialog = true },
                        totalCharacterCardCount = totalCharacterCardCount,
                        characterCardOperationState = characterCardOperationState,
                        characterCardOperationMessage = characterCardOperationMessage,
                        onExportCharacterCards = {
                            scope.launch {
                                characterCardOperationState = CharacterCardOperation.EXPORTING
                                characterCardOperationMessage = ""
                                try {
                                    val filePath = characterCardManager.exportAllCharacterCardsToBackupFile()
                                    if (filePath != null) {
                                        characterCardOperationState = CharacterCardOperation.EXPORTED
                                        characterCardOperationMessage =
                                            resources.getString(
                                                R.string.backup_character_cards_export_result_success,
                                                totalCharacterCardCount,
                                                filePath,
                                            )
                                        refreshDirectoryStats()
                                    } else {
                                        characterCardOperationState = CharacterCardOperation.FAILED
                                        characterCardOperationMessage =
                                            resources.getString(R.string.backup_export_failed_create_file)
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (e: Exception) {
                                    AppLogger.e("ChatBackupSettings", "Character card export failed", e)
                                    characterCardOperationState = CharacterCardOperation.FAILED
                                    characterCardOperationMessage =
                                        resources.getString(
                                            R.string.backup_export_failed_with_reason,
                                            e.localizedMessage ?: e.toString(),
                                        )
                                }
                            }
                        },
                        onImportCharacterCards = {
                            val intent =
                                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                    type = "application/json"
                                }
                            characterCardFilePickerLauncher.launch(intent)
                        },
                        totalMemoryCount = totalMemoryCount,
                        totalMemoryLinkCount = totalMemoryLinkCount,
                        memoryOperationState = memoryOperationState,
                        memoryOperationMessage = memoryOperationMessage,
                        onExportMemories = { showExportProfileDialog = true },
                        onImportMemories = {
                            val intent =
                                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                    type = "application/json"
                                }
                            memoryFilePickerLauncher.launch(intent)
                        },
                        totalModelConfigCount = totalModelConfigCount,
                        modelConfigOperationState = modelConfigOperationState,
                        modelConfigOperationMessage = modelConfigOperationMessage,
                        onExportModelConfigs = {
                            // SNAP-12: 写入明文 API 密钥前先弹出风险确认对话框，经用户确认后再落盘。
                            showModelConfigExportConfirmDialog = true
                        },
                        onImportModelConfigs = {
                            val intent =
                                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                    type = "application/json"
                                }
                            modelConfigFilePickerLauncher.launch(intent)
                        },
                        actionsEnabled = !isCriticalOperationRunning,
                    )
                }

                BackupSettingsTab.SYSTEM -> {
                    BackupSystemTab(
                        isRoomDbDailyBackupEnabled = isRoomDbDailyBackupEnabled,
                        isSavingDailyBackup = isSavingDailyBackup,
                        dailyBackupError = dailyBackupError,
                        roomDbMaxBackupCount = roomDbMaxBackupCount,
                        isSavingMaxBackupCount = isSavingMaxBackupCount,
                        roomDbLastSuccessTime = roomDbLastSuccessTime,
                        roomDbLastError = roomDbLastError,
                        recentRoomDbBackups = directoryStats.recentRoomDbBackups,
                        roomDbBackupOperationState = roomDbBackupOperationState,
                        roomDbBackupOperationMessage = roomDbBackupOperationMessage,
                        roomDbRestoreOperationState = roomDbRestoreOperationState,
                        roomDbRestoreOperationMessage = roomDbRestoreOperationMessage,
                        onToggleDailyBackup = { enabled ->
                            isSavingDailyBackup = true
                            dailyBackupError = null
                            scope.launch {
                                try {
                                    roomDbBackupPreferences.setDailyBackupEnabled(enabled)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    AppLogger.e("ChatBackupSettings", "Cannot save daily backup setting", failure)
                                    dailyBackupError = failure.localizedMessage ?: failure.toString()
                                } finally {
                                    isSavingDailyBackup = false
                                }
                            }
                        },
                        onDecreaseMaxBackupCount = {
                            val current = roomDbMaxBackupCount ?: return@BackupSystemTab
                            if (isSavingMaxBackupCount || current <= 1) return@BackupSystemTab
                            val next = (current - 1).coerceAtLeast(1)
                            isSavingMaxBackupCount = true
                            scope.launch {
                                try {
                                    roomDbBackupPreferences.setMaxBackupCount(next)
                                    withContext(Dispatchers.IO) {
                                        RoomDatabaseBackupManager.pruneExcessBackups(context)
                                    }
                                    refreshDirectoryStats()
                                } finally {
                                    isSavingMaxBackupCount = false
                                }
                            }
                        },
                        onIncreaseMaxBackupCount = {
                            val current = roomDbMaxBackupCount ?: return@BackupSystemTab
                            if (isSavingMaxBackupCount || current >= 100) return@BackupSystemTab
                            val next = (current + 1).coerceAtMost(100)
                            isSavingMaxBackupCount = true
                            scope.launch {
                                try {
                                    roomDbBackupPreferences.setMaxBackupCount(next)
                                } finally {
                                    isSavingMaxBackupCount = false
                                }
                            }
                        },
                        onBackupRoomDbNow = {
                            scope.launch {
                                roomDbBackupOperationState = RoomDatabaseBackupOperation.BACKING_UP
                                try {
                                    val result =
                                        withContext(Dispatchers.IO) {
                                            RoomDatabaseBackupManager.backupIfNeeded(context, force = true)
                                        }
                                    roomDbBackupOperationState = RoomDatabaseBackupOperation.SUCCESS
                                    roomDbBackupOperationMessage =
                                        result.backupFile?.absolutePath
                                            ?: resources.getString(R.string.backup_operation_failed)
                                    refreshDirectoryStats()
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (e: Exception) {
                                    roomDbBackupOperationState = RoomDatabaseBackupOperation.FAILED
                                    roomDbBackupOperationMessage = e.localizedMessage ?: e.toString()
                                    runCatching {
                                        roomDbBackupPreferences.markFailure(roomDbBackupOperationMessage)
                                    }
                                }
                            }
                        },
                        onRestoreRoomDbFromFile = {
                            val intent =
                                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    type = "*/*"
                                    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip"))
                                }
                            roomDbRestoreFilePickerLauncher.launch(intent)
                        },
                        onRestoreRecentRoomDbFile = { file ->
                            pendingRoomDbRestoreFile = file
                            pendingRoomDbRestoreUri = null
                            showRoomDbRestoreConfirmDialog = true
                        },
                        rawSnapshotOperationState = rawSnapshotOperationState,
                        rawSnapshotOperationMessage = rawSnapshotOperationMessage,
                        onBackupRawSnapshotNow = {
                            // SNAP-01: 导出文件快照前先确认备份范围与敏感凭据策略（默认不包含模型 API 密钥）。
                            rawSnapshotIncludeModelCredentials = false
                            showRawSnapshotExportConfirmDialog = true
                        },
                        onRestoreRawSnapshotFromFile = {
                            val intent =
                                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    type = "*/*"
                                    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip"))
                                }
                            rawSnapshotRestoreFilePickerLauncher.launch(intent)
                        },
                        isCriticalOperationRunning = isCriticalOperationRunning,
                    )
                }
            }
        }
    }

    if (showDeleteConfirmDialog) {
        DeleteConfirmationDialog(
            onDismiss = { showDeleteConfirmDialog = false },
            onConfirm = {
                showDeleteConfirmDialog = false
                scope.launch {
                    operationState = ChatHistoryOperation.DELETING
                    try {
                        val result = deleteAllChatHistories(context)
                        operationState = ChatHistoryOperation.DELETED
                        val skippedText =
                            if (result.skippedLockedCount > 0) {
                                resources.getString(
                                    R.string.backup_delete_skipped_locked,
                                    result.skippedLockedCount,
                                )
                            } else {
                                ""
                            }
                        operationMessage =
                            resources.getString(
                                R.string.backup_delete_result_success,
                                result.deletedCount,
                            ) + skippedText
                        conversationAuditStorageSummary = conversationAuditRepository.getStorageSummary()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        operationState = ChatHistoryOperation.FAILED
                        operationMessage =
                            resources.getString(
                                R.string.backup_clear_failed_with_reason,
                                e.localizedMessage ?: e.toString(),
                            )
                    }
                }
            },
        )
    }

    if (showMemoryImportStrategyDialog) {
        MemoryImportStrategyDialog(
            onDismiss = {
                showMemoryImportStrategyDialog = false
                pendingMemoryImportUri = null
            },
            onConfirm = { strategy ->
                showMemoryImportStrategyDialog = false
                val uri = pendingMemoryImportUri
                pendingMemoryImportUri = null

                if (uri != null) {
                    scope.launch {
                        memoryOperationState = MemoryOperation.IMPORTING
                        try {
                            val importRepo = MemoryRepository(context, selectedImportProfileId)
                            val result = importMemoriesFromUri(context, importRepo, uri, strategy)
                            memoryOperationState = MemoryOperation.IMPORTED
                            val profileName =
                                allProfiles.find { it.id == selectedImportProfileId }?.name
                                    ?: selectedImportProfileId
                            memoryOperationMessage =
                                resources.getString(
                                    R.string.backup_memory_import_result_success,
                                    profileName,
                                    result.newMemories,
                                    result.updatedMemories,
                                    result.skippedMemories,
                                    result.newLinks,
                                )

                            if (selectedImportProfileId == activeProfileId) {
                                memoryRepo?.let { repo ->
                                    val (memCount, linkCount) = loadMemoryStats(repo)
                                    totalMemoryCount = memCount
                                    totalMemoryLinkCount = linkCount
                                }
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (e: Exception) {
                            AppLogger.e("ChatBackupSettings", "Memory import failed", e)
                            memoryOperationState = MemoryOperation.FAILED
                            memoryOperationMessage =
                                resources.getString(
                                    R.string.backup_import_failed_with_reason,
                                    e.localizedMessage ?: e.toString(),
                                )
                        }
                    }
                }
            },
        )
    }

    if (showExportProfileDialog) {
        ProfileSelectionDialog(
            title = stringResource(R.string.select_export_profile),
            profiles = allProfiles,
            selectedProfileId = selectedExportProfileId,
            onProfileSelected = { selectedExportProfileId = it },
            onDismiss = { showExportProfileDialog = false },
            onConfirm = {
                showExportProfileDialog = false
                scope.launch {
                    memoryOperationState = MemoryOperation.EXPORTING
                    try {
                        val exportRepo = MemoryRepository(context, selectedExportProfileId)
                        val exportFile = exportMemoriesToBackupFile(exportRepo)
                        val (memoryCount, linkCount) = loadMemoryStats(exportRepo)
                        memoryOperationState = MemoryOperation.EXPORTED
                        val profileName =
                            allProfiles.find { it.id == selectedExportProfileId }?.name
                                ?: selectedExportProfileId
                        memoryOperationMessage =
                            resources.getString(
                                R.string.backup_memory_export_result_success,
                                profileName,
                                memoryCount,
                                linkCount,
                                exportFile.absolutePath,
                            )
                        refreshDirectoryStats()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        AppLogger.e("ChatBackupSettings", "Memory export failed", e)
                        memoryOperationState = MemoryOperation.FAILED
                        memoryOperationMessage =
                            resources.getString(
                                R.string.backup_export_failed_with_reason,
                                e.localizedMessage ?: e.toString(),
                            )
                    }
                }
            },
        )
    }

    if (showImportProfileDialog) {
        ProfileSelectionDialog(
            title = stringResource(R.string.select_import_profile),
            profiles = allProfiles,
            selectedProfileId = selectedImportProfileId,
            onProfileSelected = { selectedImportProfileId = it },
            onDismiss = {
                showImportProfileDialog = false
                pendingMemoryImportUri = null
            },
            onConfirm = {
                showImportProfileDialog = false
                showMemoryImportStrategyDialog = true
            },
        )
    }

    if (showChatExportSelectionDialog) {
        ChatHistoryExportSelectionDialog(
            chatHistories = chatHistories,
            selectedChatIds = selectedExportChatIds,
            onSelectionChanged = { selectedExportChatIds = it },
            onDismiss = {
                showChatExportSelectionDialog = false
                selectedExportChatIds = emptySet()
            },
            onConfirm = {
                showChatExportSelectionDialog = false
                showExportFormatDialog = true
            },
        )
    }

    if (showExportFormatDialog) {
        ExportFormatDialog(
            selectedFormat = selectedExportFormat,
            onFormatSelected = { selectedExportFormat = it },
            onDismiss = {
                showExportFormatDialog = false
                selectedExportChatIds = emptySet()
            },
            onConfirm = {
                showExportFormatDialog = false
                scope.launch {
                    operationState = ChatHistoryOperation.EXPORTING
                    isLongTextExport = false
                    longTextExportProgress = 0f
                    longTextExportProcessedCharacters = 0L
                    longTextExportTotalCharacters = 0L
                    try {
                        val exportResult =
                            chatHistoryManager.exportChatHistoriesToDownloads(
                                selectedChatIds = selectedExportChatIds,
                                format = selectedExportFormat,
                                onProgress = { progress ->
                                    isLongTextExport = progress.isLongText
                                    longTextExportProgress = progress.progress
                                    longTextExportProcessedCharacters = progress.processedCharacters
                                    longTextExportTotalCharacters = progress.totalCharacters
                                },
                            )
                        if (exportResult != null) {
                            operationState = ChatHistoryOperation.EXPORTED
                            val formatName =
                                when (selectedExportFormat) {
                                    ExportFormat.JSON -> resources.getString(R.string.backup_format_json)
                                    ExportFormat.MARKDOWN -> resources.getString(R.string.backup_format_markdown)
                                    ExportFormat.HTML -> resources.getString(R.string.backup_format_html)
                                    ExportFormat.TXT -> resources.getString(R.string.backup_format_txt)
                                    ExportFormat.CSV -> "CSV"
                                }
                            operationMessage =
                                resources.getString(
                                    R.string.backup_chat_export_result_success,
                                    exportResult.chatCount,
                                    formatName,
                                    exportResult.filePath,
                                )
                            refreshDirectoryStats()
                        } else {
                            operationState = ChatHistoryOperation.FAILED
                            operationMessage = resources.getString(R.string.backup_export_failed_create_file)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        AppLogger.e("ChatBackupSettings", "Chat export failed", e)
                        operationState = ChatHistoryOperation.FAILED
                        operationMessage =
                            resources.getString(
                                R.string.backup_export_failed_with_reason,
                                e.localizedMessage ?: e.toString(),
                            )
                    } finally {
                        selectedExportChatIds = emptySet()
                    }
                }
            },
        )
    }

    if (showImportFormatDialog) {
        ImportFormatDialog(
            selectedFormat = selectedImportFormat,
            onFormatSelected = { selectedImportFormat = it },
            onDismiss = {
                showImportFormatDialog = false
                pendingImportUri = null
            },
            onConfirm = {
                showImportFormatDialog = false
                pendingImportUri?.let { uri ->
                    val format = selectedImportFormat
                    scope.launch {
                        operationState = ChatHistoryOperation.IMPORTING
                        val outcome = try {
                            importChatsAndRefreshSummary(
                                importChats = { chatHistoryManager.importChatHistoriesFromUri(uri, format) },
                                refresh = { conversationAuditRepository.getStorageSummary() },
                            )
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (e: Exception) {
                            currentCoroutineContext().ensureActive()
                            AppLogger.e("ChatBackupSettings", "Chat import failed", e)
                            operationState = ChatHistoryOperation.FAILED
                            operationMessage = resources.getString(
                                R.string.backup_import_failed_with_reason,
                                e.localizedMessage ?: e.toString(),
                            )
                            return@launch
                        } finally {
                            pendingImportUri = null
                        }
                        val importResult = outcome.result
                        val receipt =
                            if (importResult.total > 0) {
                                val formatName =
                                    when (format) {
                                        ChatFormat.KIYORI_AUDIT -> resources.getString(R.string.backup_format_kiyori_audit)
                                        ChatFormat.OPERIT -> resources.getString(R.string.backup_format_operit)
                                        ChatFormat.CHATGPT -> resources.getString(R.string.backup_format_chatgpt)
                                        ChatFormat.CHATBOX -> resources.getString(R.string.backup_format_chatbox)
                                        ChatFormat.MARKDOWN -> resources.getString(R.string.backup_format_markdown)
                                        ChatFormat.GENERIC_JSON -> resources.getString(R.string.backup_format_generic_json)
                                        ChatFormat.CLAUDE -> resources.getString(R.string.backup_format_claude)
                                        else -> resources.getString(R.string.backup_format_unknown)
                                    }
                                val skippedText =
                                    if (importResult.skipped > 0) {
                                        resources.getString(
                                            R.string.backup_import_result_skipped,
                                            importResult.skipped,
                                        )
                                    } else {
                                        ""
                                    }
                                resources.getString(
                                    R.string.backup_import_result_success,
                                    formatName,
                                    importResult.new,
                                    importResult.updated,
                                    skippedText,
                                )
                            } else {
                                resources.getString(R.string.backup_import_result_failed)
                            }
                        operationState = outcome.operation
                        operationMessage = if (outcome.summary == null) {
                            val title = resources.getString(R.string.conversation_audit_storage_title)
                            val warning = resources.getString(R.string.uidebugger_error_refresh_failed)
                            "$receipt\n$title · $warning"
                        } else {
                            conversationAuditStorageSummary = outcome.summary
                            receipt
                        }
                    }
                }
            },
        )
    }

    if (showModelConfigExportConfirmDialog) {
        ModelConfigExportWarningDialog(
            exportPath = KiyoriBackupPaths.modelConfigPath().absolutePath,
            onDismiss = { showModelConfigExportConfirmDialog = false },
            onConfirm = {
                showModelConfigExportConfirmDialog = false
                scope.launch {
                    modelConfigOperationState = ModelConfigOperation.EXPORTING
                    try {
                        val exportFile = exportModelConfigsToBackupFile(modelConfigManager)
                        exportedModelConfigPath = exportFile.absolutePath
                        modelConfigOperationState = ModelConfigOperation.EXPORTED
                        modelConfigOperationMessage =
                            resources.getString(
                                R.string.backup_export_result_success,
                                exportedModelConfigPath,
                            )
                        refreshDirectoryStats()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        AppLogger.e("ChatBackupSettings", "Model config export failed", e)
                        modelConfigOperationState = ModelConfigOperation.FAILED
                        modelConfigOperationMessage =
                            resources.getString(
                                R.string.backup_export_failed_with_reason,
                                e.localizedMessage ?: e.toString(),
                            )
                    }
                }
            },
        )
    }

    if (showModelConfigExportWarning) {
        ModelConfigExportWarningDialog(
            exportPath = exportedModelConfigPath,
            onDismiss = {
                showModelConfigExportWarning = false
                modelConfigOperationMessage =
                    resources.getString(
                        R.string.backup_export_result_success,
                        exportedModelConfigPath,
                    )
            },
        )
    }

    if (showRawSnapshotExportConfirmDialog) {
        KiyoriAlertDialog(
            onDismissRequest = { showRawSnapshotExportConfirmDialog = false },
            title = { Text("确认生成文件快照备份") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text =
                            "快照将导出至公共下载目录（${KiyoriBackupPaths.rawSnapshotPath().absolutePath}），" +
                                "包含应用内部 files、shared_prefs、datastore、databases 及外部 files。" +
                                "GitHub 凭据与大型终端环境默认排除；为降低明文密钥泄露风险，模型 API 密钥默认不包含。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable { rawSnapshotIncludeModelCredentials = !rawSnapshotIncludeModelCredentials }
                                .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(
                            checked = rawSnapshotIncludeModelCredentials,
                            onCheckedChange = { rawSnapshotIncludeModelCredentials = it },
                        )
                        Text(
                            text = "包含模型 API 密钥与配置（会以未加密形式打包）",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val includeCredentials = rawSnapshotIncludeModelCredentials
                        showRawSnapshotExportConfirmDialog = false
                        scope.launch {
                            rawSnapshotOperationState = RawSnapshotOperation.BACKING_UP
                            rawSnapshotOperationMessage =
                                resources.getString(R.string.backup_raw_snapshot_progress_preparing)
                            try {
                                val outFile =
                                    RawSnapshotBackupManager.exportToBackupDir(
                                        context = context,
                                        options = RawSnapshotBackupManager.SnapshotOptions(
                                            includeTerminalData = false,
                                            includeModelCredentials = includeCredentials,
                                        ),
                                        onProgress = { progress ->
                                            val suffix = progress.percent?.let { " $it%" } ?: ""
                                            rawSnapshotOperationMessage =
                                                when (progress.stage) {
                                                    RawSnapshotBackupManager.ExportProgress.PREPARING ->
                                                        resources.getString(R.string.backup_raw_snapshot_progress_preparing)
                                                    RawSnapshotBackupManager.ExportProgress.SCANNING_FILES ->
                                                        progress.scannedFiles?.let { scanned ->
                                                            resources.getString(
                                                                R.string.backup_raw_snapshot_progress_scanning_files_with_count,
                                                                scanned,
                                                            )
                                                        } ?: resources.getString(R.string.backup_raw_snapshot_progress_scanning_files)
                                                    RawSnapshotBackupManager.ExportProgress.ZIPPING_FILES ->
                                                        resources.getString(R.string.backup_raw_snapshot_progress_zipping_files) + suffix
                                                    RawSnapshotBackupManager.ExportProgress.ZIPPING_EXTERNAL_FILES ->
                                                        resources.getString(R.string.backup_raw_snapshot_progress_zipping_external_files) + suffix
                                                    RawSnapshotBackupManager.ExportProgress.ZIPPING_SHARED_PREFS ->
                                                        resources.getString(R.string.backup_raw_snapshot_progress_zipping_shared_prefs)
                                                    RawSnapshotBackupManager.ExportProgress.ZIPPING_DATASTORE ->
                                                        resources.getString(R.string.backup_raw_snapshot_progress_zipping_datastore)
                                                    RawSnapshotBackupManager.ExportProgress.ZIPPING_DATABASES ->
                                                        resources.getString(R.string.backup_raw_snapshot_progress_zipping_databases)
                                                    RawSnapshotBackupManager.ExportProgress.FINALIZING ->
                                                        resources.getString(R.string.backup_raw_snapshot_progress_finalizing)
                                                }
                                        },
                                    )
                                rawSnapshotOperationState = RawSnapshotOperation.BACKUP_SUCCESS
                                rawSnapshotOperationMessage = outFile.absolutePath
                                refreshDirectoryStats()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (e: Exception) {
                                AppLogger.e("ChatBackupSettings", "Raw snapshot backup failed", e)
                                rawSnapshotOperationState = RawSnapshotOperation.FAILED
                                rawSnapshotOperationMessage = e.localizedMessage ?: e.toString()
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.backup_raw_snapshot_backup_now))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRawSnapshotExportConfirmDialog = false }) {
                    Text(stringResource(R.string.backup_room_db_restore_cancel_action))
                }
            },
        )
    }

    if (showRoomDbRestoreConfirmDialog) {
        val targetName =
            pendingRoomDbRestoreFile?.name
                ?: pendingRoomDbRestoreUri?.lastPathSegment
                ?: "-"

        KiyoriAlertDialog(
            onDismissRequest = {
                showRoomDbRestoreConfirmDialog = false
                pendingRoomDbRestoreUri = null
                pendingRoomDbRestoreFile = null
            },
            title = { Text(stringResource(R.string.backup_room_db_restore_confirm_title)) },
            text = { Text(stringResource(R.string.backup_room_db_restore_confirm_message, targetName)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRoomDbRestoreConfirmDialog = false
                        val uri = pendingRoomDbRestoreUri
                        val file = pendingRoomDbRestoreFile
                        pendingRoomDbRestoreUri = null
                        pendingRoomDbRestoreFile = null

                        scope.launch {
                            roomDbRestoreOperationState = RoomDatabaseRestoreOperation.RESTORING
                            roomDbRestoreOperationMessage = ""
                            try {
                                withContext(Dispatchers.IO) {
                                    if (file != null) {
                                        RoomDatabaseRestoreManager.restoreFromBackupFile(context, file)
                                    } else if (uri != null) {
                                        runCatching {
                                            context.contentResolver.takePersistableUriPermission(
                                                uri,
                                                Intent.FLAG_GRANT_READ_URI_PERMISSION,
                                            )
                                        }
                                        RoomDatabaseRestoreManager.restoreFromBackupUri(context, uri)
                                    } else {
                                        throw IllegalStateException("No restore target")
                                    }
                                }
                                roomDbRestoreOperationState = RoomDatabaseRestoreOperation.SUCCESS
                                roomDbRestoreOperationMessage = targetName
                                showRoomDbRestoreRestartDialog = true
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (e: Exception) {
                                AppLogger.e("ChatBackupSettings", "Room DB restore failed", e)
                                roomDbRestoreOperationState = RoomDatabaseRestoreOperation.FAILED
                                roomDbRestoreOperationMessage = e.localizedMessage ?: e.toString()
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.backup_room_db_restore_confirm_action))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showRoomDbRestoreConfirmDialog = false
                        pendingRoomDbRestoreUri = null
                        pendingRoomDbRestoreFile = null
                    },
                ) {
                    Text(stringResource(R.string.backup_room_db_restore_cancel_action))
                }
            },
        )
    }

    if (showRawSnapshotRestoreConfirmDialog) {
        val targetName = pendingRawSnapshotRestoreUri?.lastPathSegment ?: "-"
        KiyoriAlertDialog(
            onDismissRequest = {
                showRawSnapshotRestoreConfirmDialog = false
                pendingRawSnapshotRestoreUri = null
            },
            title = { Text(stringResource(R.string.backup_raw_snapshot_restore_confirm_title)) },
            text = { Text(stringResource(R.string.backup_raw_snapshot_restore_confirm_message, targetName)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRawSnapshotRestoreConfirmDialog = false
                        val uri = pendingRawSnapshotRestoreUri
                        pendingRawSnapshotRestoreUri = null
                        if (uri != null) {
                            scope.launch {
                                rawSnapshotOperationState = RawSnapshotOperation.RESTORING
                                rawSnapshotOperationMessage =
                                    resources.getString(R.string.backup_raw_snapshot_progress_preparing)
                                try {
                                    runCatching {
                                        context.contentResolver.takePersistableUriPermission(
                                            uri,
                                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                                        )
                                    }
                                    RawSnapshotBackupManager.restoreFromBackupUri(
                                        context = context,
                                        uri = uri,
                                        onProgress = { progress ->
                                            rawSnapshotOperationMessage =
                                                when (progress) {
                                                    RawSnapshotBackupManager.RestoreProgress.PREPARING ->
                                                        resources.getString(R.string.backup_raw_snapshot_progress_preparing)
                                                    RawSnapshotBackupManager.RestoreProgress.READING_ZIP ->
                                                        resources.getString(R.string.backup_raw_snapshot_progress_reading_zip)
                                                    RawSnapshotBackupManager.RestoreProgress.EXTRACTING ->
                                                        resources.getString(R.string.backup_raw_snapshot_progress_extracting)
                                                    RawSnapshotBackupManager.RestoreProgress.REPLACING_FILES ->
                                                        resources.getString(R.string.backup_raw_snapshot_progress_replacing_files)
                                                    RawSnapshotBackupManager.RestoreProgress.REPLACING_EXTERNAL_FILES ->
                                                        resources.getString(R.string.backup_raw_snapshot_progress_replacing_external_files)
                                                    RawSnapshotBackupManager.RestoreProgress.REPLACING_SHARED_PREFS ->
                                                        resources.getString(R.string.backup_raw_snapshot_progress_replacing_shared_prefs)
                                                    RawSnapshotBackupManager.RestoreProgress.REPLACING_DATASTORE ->
                                                        resources.getString(R.string.backup_raw_snapshot_progress_replacing_datastore)
                                                    RawSnapshotBackupManager.RestoreProgress.REPLACING_DATABASES ->
                                                        resources.getString(R.string.backup_raw_snapshot_progress_replacing_databases)
                                                    RawSnapshotBackupManager.RestoreProgress.FINALIZING ->
                                                        resources.getString(R.string.backup_raw_snapshot_progress_finalizing)
                                                }
                                        },
                                    )
                                    rawSnapshotOperationState = RawSnapshotOperation.RESTORE_SUCCESS
                                    rawSnapshotOperationMessage = targetName
                                    showRawSnapshotRestoreRestartDialog = true
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (e: Exception) {
                                    AppLogger.e("ChatBackupSettings", "Raw snapshot restore failed", e)
                                    rawSnapshotOperationState = RawSnapshotOperation.FAILED
                                    rawSnapshotOperationMessage = e.localizedMessage ?: e.toString()
                                }
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.backup_raw_snapshot_restore_confirm_action))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showRawSnapshotRestoreConfirmDialog = false
                        pendingRawSnapshotRestoreUri = null
                    },
                ) {
                    Text(stringResource(R.string.backup_raw_snapshot_restore_cancel_action))
                }
            },
        )
    }

    val needsRestartForRoom =
        showRoomDbRestoreRestartDialog ||
            (maintenanceState == MaintenanceState.RESTART_REQUIRED && maintenanceReason == "room_db_restore")
    val needsRestartForSnapshot =
        showRawSnapshotRestoreRestartDialog ||
            (maintenanceState == MaintenanceState.RESTART_REQUIRED && maintenanceReason != "room_db_restore")
    val needsRecoveryRestart = maintenanceState == MaintenanceState.RECOVERY_REQUIRED

    if (needsRecoveryRestart) {
        KiyoriAlertDialog(
            onDismissRequest = {},
            properties = androidx.compose.ui.window.DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
            title = { Text("数据恢复未完成，需要重启恢复") },
            text = {
                Text(
                    "恢复或回滚确认未完成，系统已锁定写入并保留上一代回滚副本以保护数据。\n原因：${maintenanceReason ?: "recovery_required"}\n\n请立即重启应用以执行启动期恢复校验。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val intent =
                            Intent(context, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                            }
                        context.startActivity(intent)
                        exitProcess(0)
                    },
                ) {
                    Text(stringResource(R.string.backup_room_db_restart_now))
                }
            },
        )
    } else if (needsRestartForRoom) {
        // 恢复完成后旧 DAO/内存缓存已与磁盘代际不一致，必须立即重启进程以防继续写入破坏恢复结果。
        KiyoriAlertDialog(
            onDismissRequest = {},
            properties = androidx.compose.ui.window.DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
            title = { Text(stringResource(R.string.backup_room_db_restart_title)) },
            text = { Text(stringResource(R.string.backup_room_db_restart_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRoomDbRestoreRestartDialog = false
                        val intent =
                            Intent(context, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                            }
                        context.startActivity(intent)
                        exitProcess(0)
                    },
                ) {
                    Text(stringResource(R.string.backup_room_db_restart_now))
                }
            },
        )
    } else if (needsRestartForSnapshot) {
        KiyoriAlertDialog(
            onDismissRequest = {},
            properties = androidx.compose.ui.window.DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
            title = { Text(stringResource(R.string.backup_raw_snapshot_restart_title)) },
            text = { Text(stringResource(R.string.backup_raw_snapshot_restart_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRawSnapshotRestoreRestartDialog = false
                        val intent =
                            Intent(context, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                            }
                        context.startActivity(intent)
                        exitProcess(0)
                    },
                ) {
                    Text(stringResource(R.string.backup_raw_snapshot_restart_now))
                }
            },
        )
    }
}
