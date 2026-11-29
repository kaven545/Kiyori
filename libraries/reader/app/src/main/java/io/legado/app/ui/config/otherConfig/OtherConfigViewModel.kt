package io.legado.app.ui.config.otherConfig

import android.net.Uri
import androidx.annotation.StringRes
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.legado.app.R
import io.legado.app.constant.AppLog
import io.legado.app.domain.gateway.AppLocaleGateway
import io.legado.app.domain.gateway.BackupSettingsGateway
import io.legado.app.domain.gateway.DirectLinkRule
import io.legado.app.domain.gateway.DirectLinkSettingsGateway
import io.legado.app.domain.gateway.DownloadCacheSettingsGateway
import io.legado.app.domain.gateway.OtherConfigSystemGateway
import io.legado.app.domain.gateway.OtherSettingsGateway
import io.legado.app.domain.gateway.ReadAloudSettingsGateway
import io.legado.app.domain.model.settings.OtherSettings
import io.legado.app.domain.model.settings.ReadAloudSettings
import io.legado.app.embedded.appCtx
import io.legado.app.help.CrashHandler
import io.legado.app.utils.FileDoc
import io.legado.app.utils.FileUtils
import io.legado.app.utils.compress.ZipUtils
import io.legado.app.utils.createFileIfNotExist
import io.legado.app.utils.createFolderIfNotExist
import io.legado.app.utils.delete
import io.legado.app.utils.externalCache
import io.legado.app.utils.find
import io.legado.app.utils.getFile
import io.legado.app.utils.list
import io.legado.app.utils.openInputStream
import io.legado.app.utils.openOutputStream
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileFilter

class OtherConfigViewModel(
    private val appLocaleGateway: AppLocaleGateway,
    private val readAloudSettingsGateway: ReadAloudSettingsGateway,
    private val otherSettingsGateway: OtherSettingsGateway,
    private val downloadCacheSettingsGateway: DownloadCacheSettingsGateway,
    private val directLinkSettingsGateway: DirectLinkSettingsGateway,
    private val systemGateway: OtherConfigSystemGateway,
    initialState: OtherConfigUiState = OtherConfigUiState(),
    private val backupSettingsGateway: BackupSettingsGateway? = null,
) : ViewModel() {

    private var clearWebViewDataJob: Job? = null
    private var restartRequested = false
    private var nextMessageId = 0L

    private val _uiState = MutableStateFlow(
        otherSettingsGateway.currentSettings.toUiState(initialState).copy(
            mediaButtonOnExit = readAloudSettingsGateway.currentSettings.mediaButtonOnExit,
            readAloudByMediaButton =
                readAloudSettingsGateway.currentSettings.readAloudByMediaButton,
            ignoreAudioFocus = readAloudSettingsGateway.currentSettings.ignoreAudioFocus,
        )
    )
    val uiState = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<OtherConfigEffect>(extraBufferCapacity = 16)
    val effects = _effects.asSharedFlow()

    init {
        viewModelScope.launch {
            appLocaleGateway.language.collect { language ->
                _uiState.update { it.copy(language = language) }
            }
        }
        updateOtherSetting { it.copy(processText = systemGateway.isProcessTextEnabled()) }
        viewModelScope.launch {
            otherSettingsGateway.settings.collect { settings ->
                _uiState.update { settings.toUiState(it) }
            }
        }
        viewModelScope.launch {
            readAloudSettingsGateway.settings.collect { preferences ->
                _uiState.update {
                    it.copy(
                        mediaButtonOnExit = preferences.mediaButtonOnExit,
                        readAloudByMediaButton = preferences.readAloudByMediaButton,
                        ignoreAudioFocus = preferences.ignoreAudioFocus,
                    )
                }
            }
        }
        loadDirectLinkConfiguration()
    }

    fun onIntent(intent: OtherConfigIntent) {
        when (intent) {
            OtherConfigIntent.RefreshBatteryStatus -> _uiState.update {
                it.copy(isBatteryIgnored = io.legado.app.utils.BatteryOptimizationUtils.isIgnoringBatteryOptimizations())
            }
            is OtherConfigIntent.LanguageChanged -> appLocaleGateway.setLanguage(intent.value)
            is OtherConfigIntent.UpdateToVariantChanged ->
                updateOtherSetting { it.copy(updateToVariant = intent.value) }
            is OtherConfigIntent.UpdateEndpointChanged ->
                updateOtherSetting { it.copy(updateEndpoint = intent.value) }
            is OtherConfigIntent.AutoCheckUpdateOnStartChanged ->
                updateOtherSetting { it.copy(autoCheckUpdateOnStart = intent.value) }
            is OtherConfigIntent.WebServiceAutoStartChanged ->
                updateOtherSetting { it.copy(webServiceAutoStart = intent.value) }
            is OtherConfigIntent.AutoRefreshChanged ->
                updateOtherSetting { it.copy(autoRefresh = intent.value) }
            is OtherConfigIntent.DefaultToReadChanged ->
                updateOtherSetting { it.copy(defaultToRead = intent.value) }
            is OtherConfigIntent.DefaultBookTreeUriChanged ->
                updateOtherSetting { it.copy(defaultBookTreeUri = intent.value) }
            is OtherConfigIntent.AntiAliasChanged ->
                updateOtherSetting { it.copy(antiAlias = intent.value) }
            is OtherConfigIntent.ReplaceEnableDefaultChanged ->
                updateOtherSetting { it.copy(replaceEnableDefault = intent.value) }
            is OtherConfigIntent.MediaButtonOnExitChanged ->
                updateReadAloudSetting { it.copy(mediaButtonOnExit = intent.value) }
            is OtherConfigIntent.ReadAloudByMediaButtonChanged ->
                updateReadAloudSetting { it.copy(readAloudByMediaButton = intent.value) }
            is OtherConfigIntent.IgnoreAudioFocusChanged ->
                updateReadAloudSetting { it.copy(ignoreAudioFocus = intent.value) }
            is OtherConfigIntent.AutoClearExpiredChanged ->
                updateOtherSetting { it.copy(autoClearExpired = intent.value) }
            is OtherConfigIntent.ShowAddToShelfAlertChanged ->
                updateOtherSetting { it.copy(showAddToShelfAlert = intent.value) }
            is OtherConfigIntent.WebServiceWakeLockChanged ->
                updateOtherSetting { it.copy(webServiceWakeLock = intent.value) }
            is OtherConfigIntent.BlockSourceBrowserChanged ->
                updateOtherSetting { it.copy(blockSourceBrowser = intent.value) }
            is OtherConfigIntent.SourceEditMaxLineChanged ->
                updateOtherSetting { it.copy(sourceEditMaxLine = intent.value) }
            is OtherConfigIntent.WebPortChanged -> {
                updateOtherSetting(
                    onSuccess = {
                        _effects.tryEmit(OtherConfigEffect.RestartWebService)
                    },
                ) { it.copy(webPort = intent.value) }
            }
            is OtherConfigIntent.ProcessTextChanged -> setProcessTextEnable(intent.value)
            is OtherConfigIntent.RecordLogChanged ->
                updateOtherSetting { it.copy(recordLog = intent.value) }
            is OtherConfigIntent.RecordHeapDumpChanged ->
                updateOtherSetting { it.copy(recordHeapDump = intent.value) }
            is OtherConfigIntent.DirectUploadUrlChanged ->
                _uiState.update { it.copy(directUploadUrl = intent.value) }
            is OtherConfigIntent.DirectDownloadUrlRuleChanged ->
                _uiState.update { it.copy(directDownloadUrlRule = intent.value) }
            is OtherConfigIntent.DirectSummaryChanged ->
                _uiState.update { it.copy(directSummary = intent.value) }
            is OtherConfigIntent.DirectCompressChanged ->
                _uiState.update { it.copy(directCompress = intent.value) }
            is OtherConfigIntent.DirectRuleChanged -> _uiState.update {
                it.copy(
                    directUploadUrl = intent.uploadUrl,
                    directDownloadUrlRule = intent.downloadUrlRule,
                    directSummary = intent.summary,
                    directCompress = intent.compress,
                )
            }
            OtherConfigIntent.ConfirmDirectLinkRule -> {
                saveDirectLinkRule()
            }
            OtherConfigIntent.TestDirectLinkRule -> testRule()
            OtherConfigIntent.DismissDirectTestResult ->
                _uiState.update { it.copy(directTestResult = null) }
            is OtherConfigIntent.ShowOverlay -> {
                _uiState.update { it.copy(activeOverlay = intent.overlay) }
                if (intent.overlay == OtherConfigOverlay.DirectLinkUpload) {
                    loadDirectLinkConfiguration()
                }
            }
            OtherConfigIntent.DismissOverlay ->
                _uiState.update { it.copy(activeOverlay = null) }

            OtherConfigIntent.RequestSystemDirectory ->
                _effects.tryEmit(OtherConfigEffect.OpenSystemDirectory)
            OtherConfigIntent.ConfirmClearWebViewData -> {
                _uiState.update { it.copy(activeOverlay = null) }
                clearWebViewData()
            }
            OtherConfigIntent.ShowCrashLogs -> showCrashLogs()
            is OtherConfigIntent.ReadCrashLog -> readCrashLog(intent.fileDoc)
            OtherConfigIntent.ClearCrashLogs -> clearCrashLogs()
            OtherConfigIntent.SaveLog -> saveLog()
            OtherConfigIntent.CreateHeapDump -> createHeapDump()

            is OtherConfigIntent.MessageShown -> {
                _uiState.update { state ->
                    state.copy(
                        pendingMessages = state.pendingMessages
                            .filterNot { it.id == intent.id }
                            .toImmutableList()
                    )
                }
            }
        }
    }

    private fun updateOtherSetting(
        onSuccess: () -> Unit = {},
        transform: (OtherSettings) -> OtherSettings,
    ) {
        viewModelScope.launch {
            runCatching { otherSettingsGateway.update(transform) }
                .onSuccess { onSuccess() }
                .onFailure { error ->
                    showMessage(error.message ?: error.javaClass.simpleName)
                }
        }
    }

    private fun updateReadAloudSetting(
        transform: (ReadAloudSettings) -> ReadAloudSettings,
    ) {
        viewModelScope.launch {
            runCatching { readAloudSettingsGateway.update(transform) }
                .onFailure { showMessage(it.localizedMessage ?: "设置失败") }
        }
    }

    private fun setProcessTextEnable(enable: Boolean) {
        viewModelScope.launch {
            val previous = systemGateway.isProcessTextEnabled()
            runCatching {
                systemGateway.setProcessTextEnabled(enable)
                otherSettingsGateway.update { it.copy(processText = enable) }
            }.onFailure {
                if (previous != enable) {
                    runCatching { systemGateway.setProcessTextEnabled(previous) }
                }
                showMessage(it.localizedMessage ?: "设置失败")
            }
        }
    }

    private fun clearWebViewData() {
        if (clearWebViewDataJob?.isActive == true || restartRequested) return

        clearWebViewDataJob = viewModelScope.launch {
            runCatching { systemGateway.clearWebViewData() }
                .onSuccess {
                    restartRequested = true
                    showMessage(R.string.clear_webview_data_success)
                    _effects.tryEmit(OtherConfigEffect.RestartApp)
                }.onFailure {
                    AppLog.put("清除 WebView 数据失败", it)
                    showMessage(R.string.clear_webview_data_failed)
                }
        }
    }

    fun saveUserAgent(input: String) {
        viewModelScope.launch {
            runCatching {
                downloadCacheSettingsGateway.update { it.copy(userAgent = input) }
            }.onFailure { showMessage(it.localizedMessage ?: "设置失败") }
        }
    }

    fun updateLocalBookDir(path: String) {
        updateOtherSetting { it.copy(defaultBookTreeUri = path) }
    }

    private fun updateDirectLinkRule(rule: DirectLinkRule) {
        _uiState.update {
            it.copy(
                directUploadUrl = rule.uploadUrl,
                directDownloadUrlRule = rule.downloadUrlRule,
                directSummary = rule.summary,
                directCompress = rule.compress,
            )
        }
    }

    private fun loadDirectLinkConfiguration() {
        viewModelScope.launch {
            runCatching {
                directLinkSettingsGateway.loadRule() to
                    directLinkSettingsGateway.loadDefaultRules()
            }.onSuccess { (rule, presets) ->
                updateDirectLinkRule(rule)
                _uiState.update { state ->
                    state.copy(
                        directRulePresets = presets.map(DirectLinkRule::toUi).toImmutableList()
                    )
                }
            }.onFailure {
                showMessage(it.localizedMessage ?: "设置失败")
            }
        }
    }

    private fun saveDirectLinkRule() {
        val state = _uiState.value
        if (state.directUploadUrl.isBlank() ||
            state.directDownloadUrlRule.isBlank() ||
            state.directSummary.isBlank()
        ) {
            showMessage(R.string.complete_required_information)
            return
        }
        val rule = DirectLinkRule(
            state.directUploadUrl,
            state.directDownloadUrlRule,
            state.directSummary,
            state.directCompress,
        )
        viewModelScope.launch {
            runCatching { directLinkSettingsGateway.saveRule(rule) }
                .onSuccess { _uiState.update { it.copy(activeOverlay = null) } }
                .onFailure { showMessage(it.localizedMessage ?: "设置失败") }
        }
    }

    private fun testRule() {
        val state = _uiState.value
        viewModelScope.launch {
            val rule = DirectLinkRule(
                state.directUploadUrl,
                state.directDownloadUrlRule,
                state.directSummary,
                state.directCompress,
            )
            runCatching { directLinkSettingsGateway.testRule(rule) }.onSuccess {
                _uiState.update { state -> state.copy(directTestResult = it) }
            }.onFailure {
                _uiState.update { state ->
                    state.copy(directTestResult = it.localizedMessage ?: "ERROR")
                }
            }
        }
    }

    private fun showMessage(@StringRes resId: Int) {
        _uiState.update {
            it.copy(
                pendingMessages = (
                    it.pendingMessages + OtherConfigMessage.resource(++nextMessageId, resId)
                ).toImmutableList()
            )
        }
    }

    private fun showMessage(message: String) {
        _uiState.update {
            it.copy(
                pendingMessages = (
                    it.pendingMessages + OtherConfigMessage.text(++nextMessageId, message)
                ).toImmutableList()
            )
        }
    }

    private fun showCrashLogs() {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { loadCrashLogFiles() } }
                .onSuccess { files ->
                    _uiState.update {
                        it.copy(
                            crashLogFiles = files,
                            activeOverlay = OtherConfigOverlay.CrashLogs,
                        )
                    }
                }
                .onFailure { showMessage(it.localizedMessage ?: "读取崩溃日志失败") }
        }
    }

    private fun readCrashLog(fileDoc: FileDoc) {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { String(fileDoc.readBytes()) } }
                .onSuccess { content ->
                    _uiState.update {
                        it.copy(
                            crashDetailTitle = fileDoc.name,
                            crashDetailContent = content,
                            activeOverlay = OtherConfigOverlay.CrashLogDetail,
                        )
                    }
                }
                .onFailure { showMessage(it.localizedMessage ?: "读取日志失败") }
        }
    }

    private fun clearCrashLogs() {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    appCtx.externalCacheDir
                        ?.getFile("crash")
                        ?.let { FileUtils.delete(it, false) }
                    val backupPath = backupSettingsGateway?.currentSettings?.backupPath
                    if (!backupPath.isNullOrEmpty()) {
                        FileDoc.fromUri(Uri.parse(backupPath), true)
                            .find("crash")
                            ?.delete()
                    }
                }
            }.onFailure {
                showMessage(it.localizedMessage ?: "清理崩溃日志失败")
            }
            runCatching { withContext(Dispatchers.IO) { loadCrashLogFiles() } }
                .onSuccess { files ->
                    _uiState.update { it.copy(crashLogFiles = files) }
                }
        }
    }

    private fun loadCrashLogFiles(): List<FileDoc> {
        val list = arrayListOf<FileDoc>()
        appCtx.externalCacheDir
            ?.getFile("crash")
            ?.listFiles(FileFilter { it.isFile })
            ?.forEach { list.add(FileDoc.fromFile(it)) }
        val backupPath = backupSettingsGateway?.currentSettings?.backupPath
        if (!backupPath.isNullOrEmpty()) {
            FileDoc.fromUri(Uri.parse(backupPath), true)
                .find("crash")
                ?.list { !it.isDir }
                ?.let { list.addAll(it) }
        }
        return list.sortedByDescending { it.name }.distinctBy { it.name }
    }

    private fun saveLog() {
        viewModelScope.launch {
            runCatching {
                val backupPath = backupSettingsGateway?.currentSettings?.backupPath ?: run {
                    showMessage(R.string.about_backup_dir_not_set)
                    return@launch
                }
                if (!otherSettingsGateway.currentSettings.recordLog) {
                    showMessage(R.string.about_log_recording_disabled)
                    delay(1500)
                }
                withContext(Dispatchers.IO) {
                    val doc = FileDoc.fromUri(backupPath.toUri(), true)
                    copyLogs(doc)
                    copyHeapDump(doc)
                }
                showMessage(R.string.about_saved_to_backup_dir)
            }.onFailure {
                AppLog.put("保存日志出错\n${it.localizedMessage}", it, true)
                showMessage(it.localizedMessage ?: "保存日志失败")
            }
        }
    }

    private fun createHeapDump() {
        viewModelScope.launch {
            runCatching {
                val backupPath = backupSettingsGateway?.currentSettings?.backupPath ?: run {
                    showMessage(R.string.about_backup_dir_not_set)
                    return@launch
                }
                if (!otherSettingsGateway.currentSettings.recordHeapDump) {
                    showMessage(R.string.about_heap_dump_recording_disabled)
                    delay(1500)
                }
                showMessage(R.string.about_heap_dump_creating)
                val saved = withContext(Dispatchers.IO) {
                    System.gc()
                    CrashHandler.doHeapDump(true)
                    val doc = FileDoc.fromUri(backupPath.toUri(), true)
                    copyHeapDump(doc)
                }
                if (saved) {
                    showMessage(R.string.about_saved_to_backup_dir)
                } else {
                    showMessage(R.string.about_heap_dump_not_found)
                }
            }.onFailure {
                AppLog.put("保存堆转储失败\n${it.localizedMessage}", it)
                showMessage(it.localizedMessage ?: "创建堆转储失败")
            }
        }
    }

    private fun copyLogs(doc: FileDoc) {
        val cacheDir = appCtx.externalCache
        val logFiles = File(cacheDir, "logs")
        val crashFiles = File(cacheDir, "crash")
        val logcatFile = File(cacheDir, "logcat.txt")
        runCatching {
            val process = Runtime.getRuntime().exec("logcat -d")
            logcatFile.outputStream().use { process.inputStream.copyTo(it) }
        }
        val zipFile = File(cacheDir, "logs.zip")
        ZipUtils.zipFiles(arrayListOf(logFiles, crashFiles, logcatFile), zipFile)
        doc.find("logs.zip")?.delete()
        zipFile.inputStream().use { input ->
            doc.createFileIfNotExist("logs.zip").openOutputStream().getOrNull()
                ?.use { input.copyTo(it) }
        }
        zipFile.delete()
    }

    private fun copyHeapDump(doc: FileDoc): Boolean {
        val heapFile = FileDoc.fromFile(File(appCtx.externalCache, "heapDump")).list()
            ?.firstOrNull() ?: return false
        doc.find("heapDump")?.delete()
        val heapDumpDoc = doc.createFolderIfNotExist("heapDump")
        heapFile.openInputStream().getOrNull()?.use { input ->
            heapDumpDoc.createFileIfNotExist(heapFile.name).openOutputStream().getOrNull()
                ?.use { input.copyTo(it) }
        }
        return true
    }
}

private fun DirectLinkRule.toUi() = DirectLinkRuleUi(
    uploadUrl = uploadUrl,
    downloadUrlRule = downloadUrlRule,
    summary = summary,
    compress = compress,
)

private fun OtherSettings.toUiState(current: OtherConfigUiState): OtherConfigUiState =
    current.copy(
        updateToVariant = updateToVariant,
        updateEndpoint = updateEndpoint,
        autoCheckUpdateOnStart = autoCheckUpdateOnStart,
        webServiceAutoStart = webServiceAutoStart,
        autoRefresh = autoRefresh,
        defaultToRead = defaultToRead,

        defaultBookTreeUri = defaultBookTreeUri,
        antiAlias = antiAlias,
        replaceEnableDefault = replaceEnableDefault,
        autoClearExpired = autoClearExpired,
        showAddToShelfAlert = showAddToShelfAlert,
        webServiceWakeLock = webServiceWakeLock,
        blockSourceBrowser = blockSourceBrowser,
        sourceEditMaxLine = sourceEditMaxLine,
        webPort = webPort,
        processText = processText,
        recordLog = recordLog,
        recordHeapDump = recordHeapDump,
        isBatteryIgnored = io.legado.app.utils.BatteryOptimizationUtils.isIgnoringBatteryOptimizations(),
    )
