package com.kiyori.feature.extensions.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kiyori.integration.ai.engines.AntigravityConnectionPlugin
import com.kiyori.integration.ai.engines.CodexConnectionPlugin
import com.kiyori.integration.ai.engines.EngineAssembly
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.EnvVarScope
import com.ai.assistance.operit.core.tools.PackageTool
import com.ai.assistance.operit.core.tools.ToolPackage
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.ai.assistance.operit.ui.features.packages.market.PublishArtifactType
import com.kiyori.app.ai.components.LocalOpenKiyoriNetworkProxy
import com.kiyori.app.ai.shell.KiyoriSettingsSelection
import com.kiyori.app.ai.shell.KiyoriSettingsSelectionOption
import com.kiyori.app.ai.shell.KiyoriSettingsSelectionSheet
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.preferences.EnvPreferences
import com.kiyori.data.preferences.ToolPkgHostEnvironmentRepository
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.settings.KiyoriSettingsSliderRow
import kotlin.math.roundToInt
import com.kiyori.data.skill.SkillRepository
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.extensions.components.EmptyState
import com.kiyori.feature.extensions.components.PackageTab
import com.kiyori.feature.extensions.dialogs.PackageDetailsDialog
import com.kiyori.feature.extensions.dialogs.ScriptExecutionDialog
import com.kiyori.feature.extensions.lists.PackagesList
import com.kiyori.feature.extensions.market.MarketInstallStateStore
import com.kiyori.feature.extensions.market.PluginCreationIntent
import com.kiyori.platform.network.KiyoriNetworkOverrideMode
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import com.kiyori.platform.network.KiyoriNetworkProxyStoreState
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.extensions.toolpkg.PackageImportOutcome
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import com.kiyori.runtime.extensions.toolpkg.isStandalonePackageFileName
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.CustomScaffold
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.LocalIsCurrentScreen
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class PackageImportFeedback(val messageId: Int, val reload: Boolean = false) {
    BUSY(R.string.package_directory_busy),
    NO_NAME(R.string.no_filename),
    PLUGIN_ONLY(R.string.plugin_toolpkg_only),
    SCRIPT_ONLY(R.string.package_script_only),
    UNSUPPORTED_TAB(R.string.current_tab_not_support_import),
    NOT_STARTED(R.string.package_import_not_started),
    REJECTED(R.string.package_import_rejected),
    VERIFY(R.string.package_import_verify, true),
    POST_INSTALL(R.string.package_import_post_install, true),
    REFRESH_FAILED(R.string.package_import_refresh_failed, true),
    PLUGIN_IMPORTED(R.string.external_plugin_imported, true),
    SCRIPT_IMPORTED(R.string.external_package_imported, true);

    val success get() = this == PLUGIN_IMPORTED || this == SCRIPT_IMPORTED
    val diagnostic get() = "PACKAGE_IMPORT/$name"
}

internal class PackageFileSelection {
    val hostKey = UUID.randomUUID().toString()
    private var pending: PackageTab? = null

    fun launch(tab: PackageTab, openPicker: () -> Unit) {
        if (pending != null) return
        pending = tab
        try {
            openPicker()
        } catch (failure: Exception) {
            pending = null
            throw failure
        }
    }

    fun consume(): PackageTab? = pending.also { pending = null }
}

internal fun importSelectedPackage(
    tab: PackageTab,
    cacheDir: File,
    displayName: () -> String?,
    open: () -> InputStream?,
    checkCancelled: () -> Unit,
    install: (String) -> PackageImportOutcome,
): PackageImportFeedback {
    var handedOff = false
    try {
        checkCancelled()
        val name = displayName()?.takeIf { it.isNotBlank() && File(it).name == it && '\\' !in it }
            ?: return PackageImportFeedback.NO_NAME
        when (tab) {
            PackageTab.PLUGINS -> if (!name.endsWith(".toolpkg", true)) return PackageImportFeedback.PLUGIN_ONLY
            PackageTab.PACKAGES -> if (!isStandalonePackageFileName(name)) {
                return PackageImportFeedback.SCRIPT_ONLY
            }
            else -> return PackageImportFeedback.UNSUPPORTED_TAB
        }

        // 保留脚本原文件名。每次独占临时目录，空流不得命中之前的同名文件。
        val dir = Files.createTempDirectory(cacheDir.toPath(), "package-import-").toFile()
        val source = File(dir, name)
        try {
            val input = open() ?: return PackageImportFeedback.NOT_STARTED
            input.use { stream ->
                source.outputStream().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        checkCancelled()
                        val count = stream.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                }
            }
            checkCancelled()
            if (source.length() == 0L) return PackageImportFeedback.NOT_STARTED
            handedOff = true
            return when (install(source.absolutePath)) {
                PackageImportOutcome.NOT_STARTED -> PackageImportFeedback.NOT_STARTED
                PackageImportOutcome.REJECTED -> PackageImportFeedback.REJECTED
                PackageImportOutcome.VERIFY -> PackageImportFeedback.VERIFY
                PackageImportOutcome.PUBLISHED_WITH_ISSUES -> PackageImportFeedback.POST_INSTALL
                PackageImportOutcome.PUBLISHED -> if (tab == PackageTab.PLUGINS) {
                    PackageImportFeedback.PLUGIN_IMPORTED
                } else PackageImportFeedback.SCRIPT_IMPORTED
            }
        } finally {
            try {
                if ((source.exists() && !source.delete()) || !dir.delete()) {
                    AppLogger.w("PackageManagerScreen", "PACKAGE_IMPORT/TEMP_CLEANUP")
                }
            } catch (_: SecurityException) {
                AppLogger.w("PackageManagerScreen", "PACKAGE_IMPORT/TEMP_CLEANUP")
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        return if (handedOff) PackageImportFeedback.VERIFY else PackageImportFeedback.NOT_STARTED
    }
}

internal enum class PackageDirectoryState(val loading: Boolean, val hasSnapshot: Boolean) {
    UNREAD(true, false), READING(true, false), READY(false, true),
    REFRESHING(true, true), UNAVAILABLE(false, false), STALE(false, true);

    fun reading() = if (hasSnapshot) REFRESHING else READING
    fun failed() = if (hasSnapshot) STALE else UNAVAILABLE
}

/** 同页只接受一次用户操作。后台目录变更通知仍须在当前操作后取得新快照。 */
internal class PackageDirectoryOperations {
    private val mutex = Mutex()
    var state by mutableStateOf(PackageDirectoryState.UNREAD)
        private set

    private suspend fun readLocked(read: suspend () -> Unit): Boolean {
        state = state.reading()
        return try {
            read()
            state = PackageDirectoryState.READY
            true
        } catch (cancelled: CancellationException) {
            state = state.failed()
            throw cancelled
        } catch (_: Exception) {
            state = state.failed()
            false
        }
    }

    suspend fun refresh(waitForTurn: Boolean = false, read: suspend () -> Unit): Boolean? {
        if (waitForTurn) mutex.lock() else if (!mutex.tryLock()) return null
        return try {
            readLocked(read)
        } finally {
            mutex.unlock()
        }
    }

    suspend fun importAndRefresh(
        importFile: suspend () -> PackageImportFeedback,
        read: suspend () -> Unit,
    ): PackageImportFeedback {
        if (!mutex.tryLock()) return PackageImportFeedback.BUSY
        val previous = state
        return try {
            state = previous.reading()
            val result = try {
                importFile()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // 无法证明异常发生在交接前，不能引导用户重新安装。
                PackageImportFeedback.VERIFY
            }
            if (!result.reload) {
                state = previous
                result
            } else if (!readLocked(read) && result.success) {
                PackageImportFeedback.REFRESH_FAILED
            } else result
        } catch (cancelled: CancellationException) {
            state = previous.failed()
            throw cancelled
        } finally {
            mutex.unlock()
        }
    }
}

@Composable
private fun PackageDirectoryStatus(state: PackageDirectoryState, onCheck: () -> Unit) {
    if (!state.hasSnapshot && state.loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    } else if (state == PackageDirectoryState.UNAVAILABLE || state == PackageDirectoryState.STALE) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(
                    if (state.hasSnapshot) R.string.package_directory_stale
                    else R.string.package_directory_unavailable
                ),
                modifier = Modifier.weight(1f),
            )
            KiyoriDialogDismissButton(stringResource(R.string.pkg_details_retry), onCheck)
        }
    }
}

@Composable
private fun PackageImportDialog(
    feedback: PackageImportFeedback,
    onDismiss: () -> Unit,
    onCheck: () -> Unit,
) {
    val context = LocalContext.current
    var copied by remember(feedback) { mutableStateOf(false) }
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.package_import_result)) },
        text = {
            Column {
                Text(stringResource(feedback.messageId))
                TextButton(onClick = {
                    context.copyPlainTextToClipboard("Kiyori", feedback.diagnostic)
                    copied = true
                }) {
                    val label = stringResource(if (copied) R.string.kiyori_dialog_copied else android.R.string.copy)
                    Text("$label · ${feedback.diagnostic}")
                }
            }
        },
        dismissButton = {
            if (feedback.reload) KiyoriDialogDismissButton(stringResource(R.string.close), onDismiss)
        },
        confirmButton = {
            if (feedback.reload) {
                KiyoriDialogConfirmButton(stringResource(R.string.package_directory_check), onCheck)
            } else {
                KiyoriDialogConfirmButton(stringResource(R.string.confirm), onDismiss)
            }
        },
    )
}

private data class PackageManagerSnapshot(
    val availablePackages: Map<String, ToolPackage>,
    val allAvailablePackages: Map<String, ToolPackage>,
    val pluginContainers: Map<String, PackageManager.ToolPkgContainerDetails>,
    val importedPackages: List<String>,
    val packageLoadErrors: Map<String, String>,
    val packageLoadErrorInfos: List<PackageManager.PackageLoadErrorInfo>
)

internal fun aiExtensionsTabOrder(): List<PackageTab> =
    listOf(
        PackageTab.PACKAGES,
        PackageTab.PLUGINS,
        PackageTab.SKILLS,
        PackageTab.MCP,
    )

private suspend fun loadPackageManagerSnapshot(
    context: android.content.Context,
    packageManager: PackageManager,
): PackageManagerSnapshot =
    withContext(Dispatchers.IO) {
        PackageManagerSnapshot(
            availablePackages =
                packageManager.getExecutableAvailablePackages(forceRefresh = true),
            allAvailablePackages = packageManager.getAvailablePackages().toMap(),
            pluginContainers =
                packageManager
                    .getToolPkgPluginContainerDetails(context)
                    .associateBy { it.packageName },
            importedPackages = packageManager.getEnabledPackageNames().toList(),
            packageLoadErrors = packageManager.getPackageLoadErrors(),
            packageLoadErrorInfos = packageManager.getPackageLoadErrorInfos(),
        )
    }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PackageManagerScreen(
    onNavigateToMCPMarket: () -> Unit = {},
    onNavigateToSkillMarket: () -> Unit = {},
    onNavigateToArtifactMarket: (PublishArtifactType) -> Unit = {},
    onStartPluginCreation: (PluginCreationIntent) -> Unit = {},
    onOpenToolPkgPluginConfig: (String, String, String, Boolean) -> Unit = { _, _, _, _ -> },
    onOpenEngineToolConnections: () -> Unit = {},
    onOpenAntigravityTools: () -> Unit = {},
    initialOpenRunParams: Boolean = false,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val toolHandler = remember { AIToolHandler.getInstance(context) }
    val packageManager = remember {
        PackageManager.getInstance(context, toolHandler)
    }
    val scope = rememberCoroutineScope()
    val skillRepository = remember { SkillRepository.getInstance(context.applicationContext) }

    val envPreferences = remember { EnvPreferences.getInstance(context) }
    val toolPkgHostEnvironmentRepository =
        remember { ToolPkgHostEnvironmentRepository.getInstance(context) }
    val apiPreferences = remember { ApiPreferences.getInstance(context) }
    val networkProxyManager = remember { KiyoriNetworkProxyManager.getInstance(context) }
    val networkProxyStoreState by networkProxyManager.configState.collectAsState()

    // State for available and imported packages
    val availablePackages = remember { mutableStateOf<Map<String, ToolPackage>>(emptyMap()) }
    val allAvailablePackages = remember { mutableStateOf<Map<String, ToolPackage>>(emptyMap()) }
    val pluginContainers =
        remember { mutableStateOf<Map<String, PackageManager.ToolPkgContainerDetails>>(emptyMap()) }
    val importedPackages = remember { mutableStateOf<List<String>>(emptyList()) }
    // UI展示用的导入状态列表，与后端状态分离
    val visibleImportedPackages = remember { mutableStateOf<List<String>>(emptyList()) }
    val directory = remember(packageManager) { PackageDirectoryOperations() }
    val directoryState = directory.state
    val isLoading = directoryState.loading

    // State for selected package and showing details
    var selectedPackage by remember { mutableStateOf<String?>(null) }
    var showDetails by remember { mutableStateOf(false) }

    // State for script execution
    var showScriptExecution by remember { mutableStateOf(false) }
    var selectedTool by remember { mutableStateOf<PackageTool?>(null) }
    var selectedToolPackageName by remember { mutableStateOf<String?>(null) }
    var scriptExecutionResult by remember { mutableStateOf<ToolResult?>(null) }

    // State for snackbar
    val snackbarHostState = remember { SnackbarHostState() }

    // Tab selection state
    var selectedTab by rememberSaveable { mutableStateOf(PackageTab.PACKAGES) }
    var scriptEnabledOnly by rememberSaveable { mutableStateOf(false) }
    var pluginEnabledOnly by rememberSaveable { mutableStateOf(false) }
    var selectedScriptCategoryKey by rememberSaveable { mutableStateOf<String?>(null) }
    // 分类来自完整目录，搜索无结果时仍保留选项，避免筛选状态来回跳变。
    val scriptCategories = remember(availablePackages.value) {
        buildScriptPackageCategories(availablePackages.value)
    }
    val effectiveScriptCategoryKey = selectedScriptCategoryKey?.takeIf { key ->
        scriptCategories.any { it.key == key }
    }
    LaunchedEffect(scriptCategories, directoryState) {
        // 首次异步加载期间保留 rememberSaveable 恢复的分类。
        if (directoryState == PackageDirectoryState.READY) selectedScriptCategoryKey = effectiveScriptCategoryKey
    }
    var pluginSearchInput by rememberSaveable { mutableStateOf("") }
    var selectedPluginCategoryKey by rememberSaveable { mutableStateOf<String?>(null) }
    val bindingRepo = remember(context) { EngineAssembly.getInstance(context).bindingRepository }
    val codexPreset by bindingRepo.codexPreset.collectAsStateWithLifecycle()
    val agyOwner = remember(context) { EngineAssembly.getInstance(context).connectionDirectory.antigravityOwner }
    val agyAccount by agyOwner.overview.collectAsStateWithLifecycle()
    val agyStored by bindingRepo.antigravityPreset.collectAsStateWithLifecycle()
    val agyPreset = AntigravityConnectionPlugin.forAccount(agyStored, agyAccount)
    var pluginEngine by rememberSaveable { mutableStateOf(PluginEngineFilter.ALL) }
    val allPlugins = remember(pluginContainers.value) {
        pluginContainers.value + (CodexConnectionPlugin.id to CodexConnectionPlugin.entry) +
            (AntigravityConnectionPlugin.id to AntigravityConnectionPlugin.entry)
    }
    val pluginDirectory = remember(allPlugins, pluginEngine) {
        if (pluginEngine == PluginEngineFilter.ALL) allPlugins else allPlugins.filterKeys(pluginEngine::includes)
    }
    val pluginEngineCounts = remember(allPlugins) {
        PluginEngineFilter.entries.associateWith { filter ->
            if (filter == PluginEngineFilter.ALL) allPlugins.size else allPlugins.keys.count(filter::includes)
        }
    }
    val enabledPlugins = remember(visibleImportedPackages.value, codexPreset.connectionEnabled, agyPreset.connectionEnabled) {
        val scripts = visibleImportedPackages.value - CodexConnectionPlugin.id - AntigravityConnectionPlugin.id
        scripts + listOfNotNull(CodexConnectionPlugin.id.takeIf { codexPreset.connectionEnabled },
            AntigravityConnectionPlugin.id.takeIf { agyPreset.connectionEnabled })
    }
    val pluginCategories = remember(pluginDirectory) { buildPluginCategories(pluginDirectory) }
    val effectivePluginCategoryKey = selectedPluginCategoryKey?.takeIf { key -> pluginCategories.any { it.key == key } }
    LaunchedEffect(pluginCategories, directoryState) {
        if (directoryState == PackageDirectoryState.READY) selectedPluginCategoryKey = effectivePluginCategoryKey
    }
    var pluginSearchQuery by rememberSaveable { mutableStateOf("") }
    var filteredPluginContainers by remember(pluginDirectory) {
        mutableStateOf<Map<String, PackageManager.ToolPkgContainerDetails>>(emptyMap())
    }
    var isPluginSearchFiltering by remember { mutableStateOf(false) }
    var packageSearchInput by rememberSaveable { mutableStateOf("") }
    var packageSearchQuery by rememberSaveable { mutableStateOf("") }
    var filteredAvailablePackages by remember { mutableStateOf<Map<String, ToolPackage>>(emptyMap()) }
    var isPackageSearchFiltering by remember { mutableStateOf(false) }
    var skillSearchInput by rememberSaveable { mutableStateOf("") }
    var skillSearchQuery by rememberSaveable { mutableStateOf("") }
    var mcpSearchInput by rememberSaveable { mutableStateOf("") }
    var mcpSearchQuery by rememberSaveable { mutableStateOf("") }

    // Environment variables drawer state
    var showEnvSheet by remember { mutableStateOf(false) }
    var showRunParamsSheet by remember { mutableStateOf(false) }
    val displayPreferences = remember(context) { DisplayPreferencesManager.getInstance(context.applicationContext) }
    val hookTimeoutSeconds by displayPreferences.toolPkgHookTimeoutSeconds.collectAsState(initial = 10)
    val visitWebWaitSeconds by displayPreferences.visitWebWaitSeconds.collectAsState(initial = 0)
    LaunchedEffect(initialOpenRunParams) {
        if (initialOpenRunParams) {
            showRunParamsSheet = true
        }
    }
    var envSnapshotRevision by remember { mutableIntStateOf(0) }
    var envVariables by
        remember {
            mutableStateOf<Map<PackageEnvironmentVariableKey, String>>(emptyMap())
        }

    val packageLoadErrors = remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val packageLoadErrorInfos =
        remember { mutableStateOf<List<PackageManager.PackageLoadErrorInfo>>(emptyList()) }
    var showPackageLoadErrorsDialog by remember { mutableStateOf(false) }
    var importFeedback by remember { mutableStateOf<PackageImportFeedback?>(null) }
    var pluginOrder by remember { mutableStateOf<List<String>>(emptyList()) }
    val pluginOrderSaveMutex = remember { Mutex() }
    var skillOrder by remember { mutableStateOf<List<String>>(emptyList()) }
    var pendingScriptProxyPackageName by remember { mutableStateOf<String?>(null) }
    val artifactCatalogRevision by MarketInstallStateStore.artifactCatalogRevision.collectAsState()
    var observedArtifactCatalogRevision by remember {
        mutableLongStateOf(artifactCatalogRevision)
    }

    fun applyPackageManagerSnapshot(snapshot: PackageManagerSnapshot) {
        availablePackages.value = snapshot.availablePackages
        allAvailablePackages.value = snapshot.allAvailablePackages
        pluginContainers.value = snapshot.pluginContainers
        importedPackages.value = snapshot.importedPackages
        packageLoadErrors.value = snapshot.packageLoadErrors
        packageLoadErrorInfos.value = snapshot.packageLoadErrorInfos
        visibleImportedPackages.value = snapshot.importedPackages.toList()
    }

    suspend fun readPackageDirectory() {
        applyPackageManagerSnapshot(loadPackageManagerSnapshot(context, packageManager))
    }

    suspend fun refreshPackageManagerSnapshot(
        showSuccessMessage: Boolean,
        showFailureMessage: Boolean,
        waitForTurn: Boolean = true,
    ): Boolean {
        val loaded = directory.refresh(waitForTurn) { readPackageDirectory() } ?: return false
        if (loaded && showSuccessMessage) {
            snackbarHostState.showSnackbar(resources.getString(R.string.package_manager_refresh_success))
        } else if (!loaded && showFailureMessage) {
            snackbarHostState.showSnackbar(resources.getString(R.string.package_directory_unavailable))
        }
        return loaded
    }

    fun recheckDirectory() {
        scope.launch {
            refreshPackageManagerSnapshot(
                showSuccessMessage = true,
                showFailureMessage = true,
                waitForTurn = false,
            )
        }
    }

    val environmentPackages by remember {
        derivedStateOf {
            val packagesMap = allAvailablePackages.value
            val imported = importedPackages.value.toSet()

            imported
                .mapNotNull { packageName ->
                    packagesMap[packageName]
                }
                .filter { toolPackage -> toolPackage.env.isNotEmpty() }
        }
    }
    var requestedEnvironmentPackageName by remember {
        mutableStateOf<String?>(null)
    }
    val visibleEnvironmentPackages by remember {
        derivedStateOf {
            val requested = requestedEnvironmentPackageName
            if (requested == null) {
                environmentPackages
            } else {
                listOfNotNull(allAvailablePackages.value[requested])
                    .filter { toolPackage -> toolPackage.env.isNotEmpty() }
            }
        }
    }

    val environmentVariableKeys by remember {
        derivedStateOf {
            visibleEnvironmentPackages
                .flatMap { toolPackage ->
                    toolPackage.env.map { envVar ->
                        when (envVar.scope) {
                            EnvVarScope.GLOBAL ->
                                PackageEnvironmentVariableKey.global(envVar.name)
                            EnvVarScope.PACKAGE ->
                                PackageEnvironmentVariableKey.packageScoped(
                                    packageName = toolPackage.name,
                                    variableName = envVar.name,
                                )
                        }
                    }
                }
                .distinct()
                .sortedWith(
                    compareBy<PackageEnvironmentVariableKey>(
                        { key -> key.scope.ordinal },
                        { key -> key.packageName },
                        { key -> key.variableName },
                    ),
                )
        }
    }

    LaunchedEffect(pluginSearchInput) {
        delay(320)
        pluginSearchQuery = pluginSearchInput.trim()
    }

    LaunchedEffect(packageSearchInput) {
        delay(320)
        packageSearchQuery = packageSearchInput.trim()
    }

    LaunchedEffect(skillSearchInput) {
        delay(320)
        skillSearchQuery = skillSearchInput.trim()
    }

    LaunchedEffect(mcpSearchInput) {
        delay(320)
        mcpSearchQuery = mcpSearchInput.trim()
    }

    LaunchedEffect(pluginDirectory, pluginSearchQuery) {
        val pluginsMap = pluginDirectory
        val searchText = pluginSearchQuery.trim()
        if (searchText.isEmpty()) {
            filteredPluginContainers = pluginsMap
            isPluginSearchFiltering = false
            return@LaunchedEffect
        }

        isPluginSearchFiltering = true
        filteredPluginContainers =
            withContext(Dispatchers.Default) {
                pluginsMap.filter { (packageName, details) ->
                    pluginMatchesSearch(
                        packageName = packageName,
                        details = details,
                        searchText = searchText
                    )
                }
            }
        isPluginSearchFiltering = false
    }

    LaunchedEffect(availablePackages.value, packageSearchQuery) {
        val packagesMap = availablePackages.value
        val searchText = packageSearchQuery.trim()
        if (searchText.isEmpty()) {
            filteredAvailablePackages = packagesMap
            isPackageSearchFiltering = false
            return@LaunchedEffect
        }

        isPackageSearchFiltering = true
        filteredAvailablePackages =
            withContext(Dispatchers.Default) {
                packagesMap.filter { (packageName, toolPackage) ->
                    packageMatchesSearch(
                        context = context,
                        packageName = packageName,
                        toolPackage = toolPackage,
                        searchText = searchText
                    )
                }
            }
        isPackageSearchFiltering = false
    }

    val selection = remember { PackageFileSelection() }
    // 新宿主使用新注册键，不能把重建前的迟到 URI 当成本次选择。
    val packageFilePicker = key(selection.hostKey) {
        rememberLauncherForActivityResult(contract = ActivityResultContracts.GetContent()) { uri ->
            val tab = selection.consume() ?: return@rememberLauncherForActivityResult
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                ensureActive()
                val feedback = directory.importAndRefresh(
                    importFile = {
                        withContext(Dispatchers.IO) {
                            importSelectedPackage(
                                tab = tab,
                                cacheDir = context.cacheDir,
                                displayName = {
                                    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                                        val index = cursor.getColumnIndex("_display_name")
                                        if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
                                    }
                                },
                                open = { context.contentResolver.openInputStream(uri) },
                                checkCancelled = { ensureActive() },
                                install = { path -> packageManager.importWithOutcome(path) { ensureActive() } },
                            )
                        }
                    },
                    read = { readPackageDirectory() },
                )
                if (feedback.success || feedback == PackageImportFeedback.BUSY) {
                    snackbarHostState.showSnackbar(resources.getString(feedback.messageId))
                } else {
                    importFeedback = feedback
                }
            }
        }
    }

    // Load packages
    LaunchedEffect(Unit) {
        refreshPackageManagerSnapshot(showSuccessMessage = false, showFailureMessage = false)
    }

    // 首次读取失败后，手动核对成功也要恢复排序并处理待打开的配置。
    LaunchedEffect(directoryState.hasSnapshot) {
        if (directoryState.hasSnapshot) {
            pluginOrder = apiPreferences.getPluginOrder()
            skillOrder = apiPreferences.getSkillOrder()
            val requestedPackageName = ToolPkgHostEnvironmentEditRequestStore.consume()
            if (requestedPackageName != null) {
                requestedEnvironmentPackageName = requestedPackageName
                val requestedPackage =
                    allAvailablePackages.value[requestedPackageName]
                        ?.takeIf { toolPackage -> toolPackage.env.isNotEmpty() }
                if (requestedPackage != null) {
                    envVariables =
                        requestedPackage.env.associate { envVar ->
                            val key =
                                when (envVar.scope) {
                                    EnvVarScope.GLOBAL ->
                                        PackageEnvironmentVariableKey.global(envVar.name)
                                    EnvVarScope.PACKAGE ->
                                        PackageEnvironmentVariableKey.packageScoped(
                                            packageName = requestedPackage.name,
                                            variableName = envVar.name,
                                        )
                                }
                            key to
                                when (key.scope) {
                                    EnvVarScope.GLOBAL ->
                                        envPreferences.getEnv(key.variableName).orEmpty()
                                    EnvVarScope.PACKAGE ->
                                        toolPkgHostEnvironmentRepository
                                            .getValue(
                                                containerPackageName =
                                                    requireNotNull(key.ownerPackageName),
                                                variableName = key.variableName,
                                            )
                                            .orEmpty()
                                }
                        }
                    showEnvSheet = true
                } else {
                    requestedEnvironmentPackageName = null
                    snackbarHostState.showSnackbar(
                        resources.getString(
                            R.string.openai_web_search_configuration_unavailable
                        )
                    )
                }
            }
        }
    }

    LaunchedEffect(artifactCatalogRevision) {
        if (artifactCatalogRevision == observedArtifactCatalogRevision) {
            return@LaunchedEffect
        }

        observedArtifactCatalogRevision = artifactCatalogRevision
        refreshPackageManagerSnapshot(
            showSuccessMessage = false,
            showFailureMessage = true,
        )
    }

    val activeSearchInput =
        when (selectedTab) {
            PackageTab.PLUGINS -> pluginSearchInput
            PackageTab.PACKAGES -> packageSearchInput
            PackageTab.SKILLS -> skillSearchInput
            PackageTab.MCP -> mcpSearchInput
        }
    val activeSearchPlaceholderRes =
        when (selectedTab) {
            PackageTab.PLUGINS -> R.string.plugin_market_search_placeholder
            PackageTab.PACKAGES -> R.string.package_market_search_placeholder
            PackageTab.SKILLS -> R.string.skill_market_search_placeholder
            PackageTab.MCP -> R.string.mcp_market_search_placeholder
        }
    val activeSearchApplying =
        when (selectedTab) {
            PackageTab.PLUGINS ->
                pluginSearchInput.trim() != pluginSearchQuery || isPluginSearchFiltering
            PackageTab.PACKAGES ->
                packageSearchInput.trim() != packageSearchQuery || isPackageSearchFiltering
            PackageTab.SKILLS -> skillSearchInput.trim() != skillSearchQuery
            PackageTab.MCP -> mcpSearchInput.trim() != mcpSearchQuery
        }

    val onActiveSearchQueryChanged: (String) -> Unit = { query ->
        when (selectedTab) {
            PackageTab.PLUGINS -> pluginSearchInput = query
            PackageTab.PACKAGES -> packageSearchInput = query
            PackageTab.SKILLS -> skillSearchInput = query
            PackageTab.MCP -> mcpSearchInput = query
        }
    }

    BindPackageManagerTopBarActions(
        selectedTab = selectedTab,
        isRefreshing = isLoading,
        onEnvironmentClick = {
            envVariables =
                environmentVariableKeys.associateWith { key ->
                    when (key.scope) {
                        EnvVarScope.GLOBAL ->
                            envPreferences.getEnv(key.variableName).orEmpty()
                        EnvVarScope.PACKAGE ->
                            toolPkgHostEnvironmentRepository
                                .getValue(
                                    containerPackageName = requireNotNull(key.ownerPackageName),
                                    variableName = key.variableName,
                                )
                                .orEmpty()
                    }
                }
            showEnvSheet = true
        },
        onRunParamsClick = { showRunParamsSheet = true },
        onMarketClick = {
            onNavigateToArtifactMarket(
                if (selectedTab == PackageTab.PLUGINS) {
                    PublishArtifactType.PACKAGE
                } else {
                    PublishArtifactType.SCRIPT
                }
            )
        },
        onImportClick = {
            if (!directory.state.loading) {
                try {
                    selection.launch(selectedTab) { packageFilePicker.launch("*/*") }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    importFeedback = PackageImportFeedback.NOT_STARTED
                }
            }
        },
        onCreateScriptClick = {},
        onRefreshClick = { recheckDirectory() },
    )
    val selectedTabColors = packageManagerTabTone(selectedTab).resolveColors()
    val tabOrder = remember { aiExtensionsTabOrder() }
    val pagerState = rememberPagerState(
        initialPage = tabOrder.indexOf(selectedTab).coerceAtLeast(0),
        pageCount = { tabOrder.size },
    )
    // 左右滑动时实时同步 selectedTab（驱动搜索框占位符、顶栏动作与 Tab 指示器）
    LaunchedEffect(pagerState.currentPage) {
        val pageTab = tabOrder.getOrNull(pagerState.currentPage)
        if (pageTab != null && pageTab != selectedTab) {
            selectedTab = pageTab
        }
    }
    val selectedTabIndex = pagerState.currentPage.coerceIn(0, tabOrder.lastIndex)
    val outerIsCurrentScreen = LocalIsCurrentScreen.current

    fun switchToTab(tab: PackageTab) {
        val targetIndex = tabOrder.indexOf(tab)
        if (targetIndex < 0) return
        selectedTab = tab
        if (pagerState.currentPage != targetIndex) {
            scope.launch {
                pagerState.animateScrollToPage(targetIndex)
            }
        }
    }

    val mist = kiyoriMistBackdropColors()
    CustomScaffold(
        modifier = Modifier.kiyoriMistBackdrop(mist),
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    modifier = Modifier.padding(16.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    snackbarData = data
                )
            }
        }
    ) { paddingValues ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
        ) {
            PackageManagerSearchField(
                query = activeSearchInput,
                onQueryChange = onActiveSearchQueryChanged,
                placeholderRes = activeSearchPlaceholderRes,
                isSearching = activeSearchApplying,
            )

            PrimaryTabRow(
                selectedTabIndex = selectedTabIndex,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                divider = {
                    HorizontalDivider(
                        thickness = KiyoriSurfaceTokens.outlineWidth,
                        color = mist.chromeHairline
                    )
                },
                indicator = {
                    if (selectedTabIndex in tabOrder.indices) {
                        TabRowDefaults.PrimaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(selectedTabIndex),
                            width = 36.dp,
                            height = 2.5.dp,
                            color = selectedTabColors.icon
                        )
                    }
                }
            ) {
                // 脚本标签
                Tab(
                    selected = selectedTab == PackageTab.PACKAGES,
                    onClick = { switchToTab(PackageTab.PACKAGES) },
                    modifier = Modifier.height(48.dp)
                ) {
                    PackageManagerTabLabel(
                        tab = PackageTab.PACKAGES,
                        title = resources.getString(R.string.ai_extensions_tab_scripts),
                        icon = Icons.Default.Extension,
                        selected = selectedTab == PackageTab.PACKAGES,
                    )
                }

                // 插件标签
                Tab(
                    selected = selectedTab == PackageTab.PLUGINS,
                    onClick = { switchToTab(PackageTab.PLUGINS) },
                    modifier = Modifier.height(48.dp)
                ) {
                    PackageManagerTabLabel(
                        tab = PackageTab.PLUGINS,
                        title = resources.getString(R.string.nav_group_plugins),
                        icon = Icons.Default.Apps,
                        selected = selectedTab == PackageTab.PLUGINS,
                    )
                }

                // Skill 标签
                Tab(
                    selected = selectedTab == PackageTab.SKILLS,
                    onClick = { switchToTab(PackageTab.SKILLS) },
                    modifier = Modifier.height(48.dp)
                ) {
                    PackageManagerTabLabel(
                        tab = PackageTab.SKILLS,
                        title = resources.getString(R.string.ai_extensions_tab_skill),
                        icon = Icons.Default.Build,
                        selected = selectedTab == PackageTab.SKILLS,
                    )
                }

                // MCP标签
                Tab(
                    selected = selectedTab == PackageTab.MCP,
                    onClick = { switchToTab(PackageTab.MCP) },
                    modifier = Modifier.height(48.dp)
                ) {
                    PackageManagerTabLabel(
                        tab = PackageTab.MCP,
                        title = resources.getString(R.string.mcp),
                        icon = Icons.Default.Cloud,
                        selected = selectedTab == PackageTab.MCP,
                    )
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                key = { index -> tabOrder[index].name },
            ) { pageIndex ->
                val pageTab = tabOrder[pageIndex]
                val isPageActive = pagerState.currentPage == pageIndex
                // 仅当前定格页持有顶栏动作绑定权，防止左右滑动过渡期 Skill / MCP 同时在组合树中互抢顶栏按钮。
                CompositionLocalProvider(
                    LocalIsCurrentScreen provides (outerIsCurrentScreen && isPageActive)
                ) {
                    when (pageTab) {
                        PackageTab.PLUGINS -> {
                            Column(modifier = Modifier.fillMaxSize()) {
                                PackageDirectoryStatus(directoryState) { recheckDirectory() }
                                if (!directoryState.hasSnapshot) return@Column
                                PluginEngineFilterRow(
                                    selected = pluginEngine,
                                    counts = pluginEngineCounts,
                                    onSelected = { engine ->
                                        if (pluginEngine != engine) {
                                            selectedPluginCategoryKey = null
                                            pluginEngine = engine
                                        }
                                    },
                                )
                                if (pluginEngine == PluginEngineFilter.CODEX && pluginDirectory.isEmpty()) {
                                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            EmptyState(message = "暂无已安装的 Codex 原生插件。Kiyori 提供的「Codex 工具连接」已归类至 Kiyori 分组；浏览 Codex 原生插件请前往扩展市场。")
                                            FilledTonalButton(
                                                onClick = onOpenEngineToolConnections,
                                                shape = KiyoriUiShapes.control,
                                            ) {
                                                Text("配置 Codex 工具连接")
                                            }
                                        }
                                    }
                                    return@Column
                                }
                                if (pluginEngine == PluginEngineFilter.ANTIGRAVITY && pluginDirectory.isEmpty()) {
                                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            EmptyState(message = "暂无已安装的 Antigravity 原生插件。Kiyori 提供的「Antigravity 工具连接」已归类至 Kiyori 分组；Antigravity 原生插件适配将在此分组呈现。")
                                            FilledTonalButton(
                                                onClick = onOpenAntigravityTools,
                                                shape = KiyoriUiShapes.control,
                                            ) {
                                                Text("配置 Antigravity 工具连接")
                                            }
                                        }
                                    }
                                    return@Column
                                }
                                if (pluginEngine == PluginEngineFilter.DSH && pluginDirectory.isEmpty()) {
                                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                                        EmptyState(message = "DSH 原生插件由本机 Host 管理。未配对时可在扩展市场浏览公开目录，配对 Host 后可在此管理已安装插件。")
                                    }
                                    return@Column
                                }
                                val enabledPluginCount = remember(pluginDirectory, enabledPlugins) {
                                    val enabledSet = enabledPlugins.toSet()
                                    pluginDirectory.keys.count { it in enabledSet }
                                }
                                PackageCategoryFilterRow(
                                    allPackageCount = pluginDirectory.size,
                                    categories = pluginCategories,
                                    selectedCategoryKey = effectivePluginCategoryKey,
                                    onCategorySelected = { selectedPluginCategoryKey = it },
                                    enabledOnly = pluginEnabledOnly,
                                    enabledCount = enabledPluginCount,
                                    onToggleEnabledOnly = { pluginEnabledOnly = !pluginEnabledOnly },
                                )
                                if (packageLoadErrorInfos.value.isNotEmpty()) {
                                    PackageLoadErrorsBanner(
                                        errorCount = packageLoadErrorInfos.value.size,
                                        onClick = { showPackageLoadErrorsDialog = true },
                                    )
                                }
                                val visiblePlugins = remember(
                                    filteredPluginContainers,
                                    effectivePluginCategoryKey,
                                    pluginEnabledOnly,
                                    enabledPlugins,
                                ) {
                                    val byCategory = filterPluginsByCategory(filteredPluginContainers, effectivePluginCategoryKey)
                                    if (!pluginEnabledOnly) byCategory
                                    else {
                                        val enabledSet = enabledPlugins.toSet()
                                        byCategory.filterKeys { it in enabledSet }
                                    }
                                }
                                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                    PluginTabContent(
                                        plugins = visiblePlugins,
                                        enabledPackageNames = enabledPlugins,
                                        isLoading = isLoading,
                                        isSearchActive = pluginSearchQuery.isNotBlank() || effectivePluginCategoryKey != null || pluginEnabledOnly,
                                        onPluginClick = { packageName ->
                                            if (packageName == CodexConnectionPlugin.id) {
                                                onOpenEngineToolConnections()
                                            } else if (packageName == AntigravityConnectionPlugin.id) {
                                                onOpenAntigravityTools()
                                            } else {
                                                selectedPackage = packageName
                                                showDetails = true
                                            }
                                        },
                                        onTogglePlugin = toggle@{ details, isChecked ->
                                            if (details.packageName == AntigravityConnectionPlugin.id) {
                                                if (!agyAccount.hasValidSessionIdentity) {
                                                    onOpenAntigravityTools()
                                                    return@toggle
                                                }
                                                val identity = agyAccount
                                                scope.launch {
                                                    try {
                                                        withContext(Dispatchers.IO) {
                                                            bindingRepo.updateAntigravityPreset {
                                                                AntigravityConnectionPlugin.forAccount(it, identity).copy(connectionEnabled = isChecked)
                                                            }
                                                        }
                                                    } catch (cancel: kotlinx.coroutines.CancellationException) {
                                                        throw cancel
                                                    } catch (_: Exception) {
                                                        snackbarHostState.showSnackbar("无法保存 Antigravity 连接设置")
                                                    }
                                                }
                                                return@toggle
                                            }
                                            if (details.packageName == CodexConnectionPlugin.id) {
                                                scope.launch {
                                                    try {
                                                        withContext(Dispatchers.IO) {
                                                            bindingRepo.updateCodexPreset { it.copy(connectionEnabled = isChecked) }
                                                        }
                                                    } catch (cancel: kotlinx.coroutines.CancellationException) {
                                                        throw cancel
                                                    } catch (_: Exception) {
                                                        snackbarHostState.showSnackbar("无法保存 Codex 连接设置")
                                                    }
                                                }
                                                return@toggle
                                            }
                                            val currentImported =
                                                visibleImportedPackages.value.toMutableList()
                                            if (isChecked) {
                                                if (!currentImported.contains(details.packageName)) {
                                                    currentImported.add(details.packageName)
                                                }
                                            } else {
                                                currentImported.remove(details.packageName)
                                                details.subpackages.forEach { subpackage ->
                                                    currentImported.remove(subpackage.packageName)
                                                }
                                            }
                                            visibleImportedPackages.value = currentImported

                                            scope.launch {
                                                try {
                                                    val updatedImported =
                                                        withContext(Dispatchers.IO) {
                                                            if (isChecked) {
                                                                packageManager.enablePackage(details.packageName)
                                                            } else {
                                                                packageManager.disablePackage(details.packageName)
                                                            }
                                                            packageManager.getEnabledPackageNames()
                                                        }

                                                    importedPackages.value = updatedImported
                                                    visibleImportedPackages.value = updatedImported.toList()
                                                } catch (e: Exception) {
                                                    AppLogger.e(
                                                        "PackageManagerScreen",
                                                        if (isChecked) "Failed to enable plugin" else "Failed to disable plugin",
                                                        e
                                                    )
                                                    visibleImportedPackages.value = importedPackages.value
                                                    snackbarHostState.showSnackbar(
                                                        message =
                                                            if (isChecked) {
                                                                resources.getString(R.string.plugin_enable_failed)
                                                            } else {
                                                                resources.getString(R.string.plugin_disable_failed)
                                                            }
                                                    )
                                                }
                                            }
                                        },
                                        loadPluginLogo = { packageName ->
                                            packageManager.readToolPkgLogoBytes(packageName)
                                        },
                                        pluginOrder = pluginOrder,
                                        onSavePluginOrder = { visibleOrder ->
                                            val newOrder = mergePluginOrder(pluginOrder, allPlugins.keys, visibleOrder)
                                            scope.launch {
                                                try {
                                                    pluginOrderSaveMutex.withLock {
                                                        // 落盘成功后再更新运行时顺序；连续拖动按原顺序提交。
                                                        apiPreferences.savePluginOrder(newOrder)
                                                        pluginOrder = newOrder
                                                        packageManager.updateToolPkgPluginOrder(newOrder - CodexConnectionPlugin.id - AntigravityConnectionPlugin.id)
                                                    }
                                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                                    throw cancelled
                                                } catch (error: Exception) {
                                                    AppLogger.e("PackageManagerScreen", "Plugin order save failed", error)
                                                    snackbarHostState.showSnackbar(resources.getString(R.string.save_failed))
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        PackageTab.PACKAGES -> {
                            Column(modifier = Modifier.fillMaxSize()) {
                                PackageDirectoryStatus(directoryState) { recheckDirectory() }
                                if (!directoryState.hasSnapshot) return@Column
                                val enabledScriptCount = remember(availablePackages.value, visibleImportedPackages.value) {
                                    val enabledSet = visibleImportedPackages.value.toSet()
                                    availablePackages.value.keys.count { it in enabledSet }
                                }
                                PackageCategoryFilterRow(
                                    allPackageCount = availablePackages.value.size,
                                    categories = scriptCategories,
                                    selectedCategoryKey = effectiveScriptCategoryKey,
                                    onCategorySelected = { selectedScriptCategoryKey = it },
                                    enabledOnly = scriptEnabledOnly,
                                    enabledCount = enabledScriptCount,
                                    onToggleEnabledOnly = { scriptEnabledOnly = !scriptEnabledOnly },
                                )
                                if (packageLoadErrorInfos.value.isNotEmpty()) {
                                    PackageLoadErrorsBanner(
                                        errorCount = packageLoadErrorInfos.value.size,
                                        onClick = { showPackageLoadErrorsDialog = true },
                                    )
                                }
                                val missingRequiredEnvPackages =
                                    remember(availablePackages.value, envSnapshotRevision, showEnvSheet) {
                                        availablePackages.value.values
                                            .filter { pkg ->
                                                pkg.env.any { envVar ->
                                                    if (!envVar.required) return@any false
                                                    val currentVal =
                                                        when (envVar.scope) {
                                                            EnvVarScope.GLOBAL -> envPreferences.getEnv(envVar.name)
                                                            EnvVarScope.PACKAGE ->
                                                                toolPkgHostEnvironmentRepository.getValue(
                                                                    containerPackageName = pkg.name,
                                                                    variableName = envVar.name,
                                                                )
                                                        }
                                                    currentVal.isNullOrBlank()
                                                }
                                            }
                                            .mapTo(mutableSetOf()) { it.name }
                                    }
                                fun openPackageEnvEditor(targetPackageName: String) {
                                    val targetPkg =
                                        allAvailablePackages.value[targetPackageName]
                                            ?.takeIf { it.env.isNotEmpty() }
                                            ?: return
                                    requestedEnvironmentPackageName = targetPackageName
                                    envVariables =
                                        targetPkg.env.associate { envVar ->
                                            val key =
                                                when (envVar.scope) {
                                                    EnvVarScope.GLOBAL ->
                                                        PackageEnvironmentVariableKey.global(envVar.name)
                                                    EnvVarScope.PACKAGE ->
                                                        PackageEnvironmentVariableKey.packageScoped(
                                                            packageName = targetPkg.name,
                                                            variableName = envVar.name,
                                                        )
                                                }
                                            key to
                                                when (key.scope) {
                                                    EnvVarScope.GLOBAL ->
                                                        envPreferences.getEnv(key.variableName).orEmpty()
                                                    EnvVarScope.PACKAGE ->
                                                        toolPkgHostEnvironmentRepository
                                                            .getValue(
                                                                containerPackageName = requireNotNull(key.ownerPackageName),
                                                                variableName = key.variableName,
                                                            )
                                                            .orEmpty()
                                                }
                                        }
                                    showEnvSheet = true
                                }
                                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                    PackageTabContent(
                                        packages = remember(
                                            filteredAvailablePackages,
                                            effectiveScriptCategoryKey,
                                            scriptEnabledOnly,
                                            visibleImportedPackages.value,
                                        ) {
                                            val byCategory = filterScriptPackagesByCategory(filteredAvailablePackages, effectiveScriptCategoryKey)
                                            if (!scriptEnabledOnly) byCategory
                                            else {
                                                val enabledSet = visibleImportedPackages.value.toSet()
                                                byCategory.filterKeys { it in enabledSet }
                                            }
                                        },
                                        enabledPackageNames = visibleImportedPackages.value,
                                        isLoading = isLoading,
                                        isSearchActive = packageSearchQuery.isNotBlank() || effectiveScriptCategoryKey != null || scriptEnabledOnly,
                                        onPackageClick = { packageName ->
                                            selectedPackage = packageName
                                            showDetails = true
                                        },
                                        onTogglePackage = { packageName, isChecked ->
                                            val currentImported =
                                                visibleImportedPackages.value.toMutableList()
                                            if (isChecked) {
                                                if (!currentImported.contains(packageName)) {
                                                    currentImported.add(packageName)
                                                }
                                            } else {
                                                currentImported.remove(packageName)
                                            }
                                            visibleImportedPackages.value = currentImported

                                            scope.launch {
                                                try {
                                                    val updatedImported =
                                                        withContext(Dispatchers.IO) {
                                                            if (isChecked) {
                                                                packageManager.enablePackage(packageName)
                                                            } else {
                                                                packageManager.disablePackage(packageName)
                                                            }
                                                            packageManager.getEnabledPackageNames()
                                                        }

                                                    importedPackages.value = updatedImported
                                                    visibleImportedPackages.value = updatedImported.toList()
                                                } catch (e: Exception) {
                                                    AppLogger.e(
                                                        "PackageManagerScreen",
                                                        if (isChecked) "Failed to import package" else "Failed to remove package",
                                                        e
                                                    )
                                                    visibleImportedPackages.value = importedPackages.value
                                                    snackbarHostState.showSnackbar(
                                                        message =
                                                            if (isChecked) {
                                                                resources.getString(R.string.package_import_failed)
                                                            } else {
                                                                resources.getString(R.string.package_remove_failed)
                                                            }
                                                    )
                                                }
                                            }
                                        },
                                        onPackageLongClick = { packageName ->
                                            pendingScriptProxyPackageName = packageName
                                        },
                                        missingRequiredEnvPackages = missingRequiredEnvPackages,
                                        onConfigureEnv = { packageName -> openPackageEnvEditor(packageName) },
                                    )
                                }
                            }
                        }

                        PackageTab.SKILLS -> {
                            Box(modifier = Modifier.fillMaxSize()) {
                                SkillConfigScreen(
                                    skillRepository = skillRepository,
                                    snackbarHostState = snackbarHostState,
                                    onNavigateToSkillMarket = onNavigateToSkillMarket,
                                    searchQuery = skillSearchQuery,
                                    skillOrder = skillOrder,
                                    onSaveSkillOrder = { newOrder ->
                                        skillOrder = newOrder
                                        scope.launch {
                                            apiPreferences.saveSkillOrder(newOrder)
                                        }
                                    },
                                )
                            }
                        }

                        PackageTab.MCP -> {
                            Box(modifier = Modifier.fillMaxSize()) {
                                MCPConfigScreen(
                                    onNavigateToMCPMarket = onNavigateToMCPMarket,
                                    searchQuery = mcpSearchQuery
                                )
                            }
                        }
                    }
                }
            }

            // Package Details Dialog
            if (showDetails && selectedPackage != null) {
                key(selectedPackage) {
                    PackageDetailsDialog(
                        packageName = selectedPackage!!,
                        packageDescription = allAvailablePackages.value[selectedPackage]?.description?.resolve(context)
                            ?: "",
                        toolPackage = allAvailablePackages.value[selectedPackage],
                        packageManager = packageManager,
                        onRunScript = { toolPackageName, tool ->
                            selectedToolPackageName = toolPackageName
                            selectedTool = tool
                            showScriptExecution = true
                        },
                        onOpenToolPkgPluginConfig = { containerPackageName, uiModuleId, title, keepAlive ->
                            showDetails = false
                            onOpenToolPkgPluginConfig(containerPackageName, uiModuleId, title, keepAlive)
                        },
                        onDismiss = {
                            showDetails = false
                            scope.launch {
                                val imported = withContext(Dispatchers.IO) { packageManager.getEnabledPackageNames() }
                                importedPackages.value = imported
                                visibleImportedPackages.value = imported.toList()
                            }
                        },
                        onPackageDeleted = {
                            showDetails = false
                            scope.launch {
                                AppLogger.d(
                                    "PackageManagerScreen",
                                    "onPackageDeleted callback triggered. Refreshing package lists."
                                )
                                if (
                                    refreshPackageManagerSnapshot(
                                        showSuccessMessage = false,
                                        showFailureMessage = true,
                                    )
                                ) {
                                    snackbarHostState.showSnackbar(resources.getString(R.string.pkg_details_deleted))
                                }
                            }
                        },
                        onConfigureEnv = { targetPackageName ->
                            val targetPkg =
                                allAvailablePackages.value[targetPackageName]
                                    ?.takeIf { it.env.isNotEmpty() }
                            if (targetPkg != null) {
                                showDetails = false
                                requestedEnvironmentPackageName = targetPackageName
                                envVariables =
                                    targetPkg.env.associate { envVar ->
                                        val key =
                                            when (envVar.scope) {
                                                EnvVarScope.GLOBAL ->
                                                    PackageEnvironmentVariableKey.global(envVar.name)
                                                EnvVarScope.PACKAGE ->
                                                    PackageEnvironmentVariableKey.packageScoped(
                                                        packageName = targetPkg.name,
                                                        variableName = envVar.name,
                                                    )
                                            }
                                        key to
                                            when (key.scope) {
                                                EnvVarScope.GLOBAL ->
                                                    envPreferences.getEnv(key.variableName).orEmpty()
                                                EnvVarScope.PACKAGE ->
                                                    toolPkgHostEnvironmentRepository
                                                        .getValue(
                                                            containerPackageName = requireNotNull(key.ownerPackageName),
                                                            variableName = key.variableName,
                                                        )
                                                        .orEmpty()
                                            }
                                    }
                                showEnvSheet = true
                            }
                        },
                    )
                }
            }

            // Script Execution Dialog
            if (showScriptExecution && selectedTool != null && selectedPackage != null) {
                key(selectedToolPackageName, selectedTool?.name) {
                    ScriptExecutionDialog(
                        packageName = selectedToolPackageName ?: selectedPackage!!,
                        tool = selectedTool!!,
                        packageManager = packageManager,
                        initialResult = scriptExecutionResult,
                        onExecuted = { result -> scriptExecutionResult = result },
                        onDismiss = {
                            showScriptExecution = false
                            scriptExecutionResult = null
                            selectedToolPackageName = null
                        }
                    )
                }
            }

            if (showEnvSheet) {
                PackageEnvironmentVariablesSheet(
                    packages = visibleEnvironmentPackages,
                    currentValues = envVariables,
                    onOpenNetworkProxy = LocalOpenKiyoriNetworkProxy.current,
                    onDismiss = {
                        showEnvSheet = false
                        requestedEnvironmentPackageName = null
                    },
                    onConfirm = { edits ->
                        val result = withContext(Dispatchers.IO) {
                            commitDualStoreEnvironmentEdits(
                                edits = edits,
                                commitGlobal = { envPreferences.compareAndSetEnvs(it) },
                                commitPackage = { toolPkgHostEnvironmentRepository.compareAndSetValues(it) },
                            )
                        }
                        when (result) {
                            is EnvironmentCommitResult.AllSaved -> {
                                envVariables = applyCommittedEditsToBaseline(envVariables, result.savedEdits)
                                envSnapshotRevision++
                            }

                            is EnvironmentCommitResult.PartialFailure -> {
                                envVariables = applyCommittedEditsToBaseline(envVariables, result.savedEdits)
                                envSnapshotRevision++
                                if (result.failureKind == EnvironmentCommitFailureKind.CONFLICT) {
                                    throw com.kiyori.data.preferences.EnvironmentEditConflictException()
                                } else {
                                    throw java.io.IOException("Partial environment persistence failed")
                                }
                            }

                            is EnvironmentCommitResult.Failed -> {
                                if (result.failureKind == EnvironmentCommitFailureKind.CONFLICT) {
                                    throw com.kiyori.data.preferences.EnvironmentEditConflictException()
                                } else {
                                    throw java.io.IOException("Environment persistence failed")
                                }
                            }
                        }
                    }
                )
            }

            if (showRunParamsSheet) {
                KiyoriModalBottomDrawer(
                    onDismissRequest = { showRunParamsSheet = false },
                ) { dismissDrawer ->
                    var hookDraft by remember(hookTimeoutSeconds) { mutableFloatStateOf(hookTimeoutSeconds.toFloat()) }
                    var waitDraft by remember(visitWebWaitSeconds) { mutableFloatStateOf(visitWebWaitSeconds.toFloat()) }
                    KiyoriDrawerScaffold(
                        title = "扩展运行参数",
                        onClose = dismissDrawer,
                    ) {
                        val mist = kiyoriMistBackdropColors()
                        com.kiyori.ui.components.settings.KiyoriSettingsGroupCard(
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                KiyoriSettingsSliderRow(
                                    title = "扩展 Hook 超时",
                                    description = "单个 ToolPkg Hook 执行的最长等待秒数（1–60 秒）",
                                    value = hookDraft,
                                    valueRange = 1f..60f,
                                    valueLabel = "${hookDraft.roundToInt()} 秒",
                                    defaultValue = 10f,
                                    onValueChange = { hookDraft = it.roundToInt().toFloat() },
                                    onValueChangeFinished = {
                                        val target = hookDraft.roundToInt().coerceIn(1, 60)
                                        scope.launch {
                                            displayPreferences.saveDisplaySettings(toolPkgHookTimeoutSeconds = target)
                                        }
                                    },
                                    onReset = {
                                        hookDraft = 10f
                                        scope.launch {
                                            displayPreferences.saveDisplaySettings(toolPkgHookTimeoutSeconds = 10)
                                        }
                                    },
                                )
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    thickness = KiyoriSurfaceTokens.outlineWidth,
                                    color = mist.rowDivider,
                                )
                                KiyoriSettingsSliderRow(
                                    title = "网页访问等待时间",
                                    description = "visit_web 工具抓取动态页面时的额外等待秒数（0–10 秒）",
                                    value = waitDraft,
                                    valueRange = 0f..10f,
                                    valueLabel = "${waitDraft.roundToInt()} 秒",
                                    defaultValue = 0f,
                                    onValueChange = { waitDraft = it.roundToInt().toFloat() },
                                    onValueChangeFinished = {
                                        val target = waitDraft.roundToInt().coerceIn(0, 10)
                                        scope.launch {
                                            displayPreferences.saveDisplaySettings(visitWebWaitSeconds = target)
                                        }
                                    },
                                    onReset = {
                                        waitDraft = 0f
                                        scope.launch {
                                            displayPreferences.saveDisplaySettings(visitWebWaitSeconds = 0)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            if (showPackageLoadErrorsDialog) {
                PackageLoadErrorsDialog(
                    errorInfos = packageLoadErrorInfos.value,
                    onDeleteSource = { sourcePath ->
                        withContext(Dispatchers.IO) { packageManager.deleteExternalPackageSource(sourcePath) }
                    },
                    onSourceDeleted = {
                        scope.launch {
                            val refreshed = refreshPackageManagerSnapshot(
                                showSuccessMessage = false,
                                showFailureMessage = true,
                            )
                            if (refreshed && packageLoadErrorInfos.value.isEmpty()) showPackageLoadErrorsDialog = false
                            if (refreshed) snackbarHostState.showSnackbar(resources.getString(R.string.package_conflict_delete_success))
                        }
                    },
                    onDismiss = { showPackageLoadErrorsDialog = false }
                )
            }

            importFeedback?.let { feedback ->
                PackageImportDialog(
                    feedback = feedback,
                    onDismiss = { importFeedback = null },
                    onCheck = {
                        importFeedback = null
                        recheckDirectory()
                    },
                )
            }

            pendingScriptProxyPackageName?.let { packageName ->
                val config =
                    (networkProxyStoreState as? KiyoriNetworkProxyStoreState.Ready)?.config
                val scriptDisplayName =
                    allAvailablePackages.value[packageName]
                        ?.displayName
                        ?.resolve(context)
                        ?.trim()
                        ?.takeIf(String::isNotBlank)
                        ?: allAvailablePackages.value[packageName]?.name?.takeIf(String::isNotBlank)
                        ?: packageName
                val currentMode =
                    config?.scriptModes?.get(packageName)
                        ?: KiyoriNetworkOverrideMode.INHERIT
                val options =
                    listOf(
                        Triple(
                            KiyoriNetworkOverrideMode.INHERIT,
                            "跟随代理模式",
                            "使用设置中的全局代理模式",
                        ),
                        Triple(
                            KiyoriNetworkOverrideMode.DIRECT,
                            "直连",
                            "不经过 Kiyori 内嵌 Mihomo；仍受系统 VPN 影响",
                        ),
                        Triple(
                            KiyoriNetworkOverrideMode.PROXY,
                            "代理",
                            "经过 Kiyori 内嵌 Mihomo",
                        ),
                    )
                KiyoriSettingsSelectionSheet(
                    selection =
                        KiyoriSettingsSelection(
                            title = "$scriptDisplayName 脚本规则",
                            currentValue =
                                options.first { option -> option.first == currentMode }.second,
                            options =
                                options.map { (mode, label, description) ->
                                    KiyoriSettingsSelectionOption(
                                        label = label,
                                        description = description,
                                        selected = mode == currentMode,
                                        onSelect = {},
                                    )
                                },
                        ),
                    onDismiss = { pendingScriptProxyPackageName = null },
                    onSelect = { option ->
                        val selectedMode =
                            options.first { (_, label, _) -> label == option.label }.first
                        pendingScriptProxyPackageName = null
                        scope.launch {
                            try {
                                networkProxyManager.updateConfig { current ->
                                    current.copy(
                                        scriptModes =
                                            if (selectedMode == KiyoriNetworkOverrideMode.INHERIT) {
                                                current.scriptModes - packageName
                                            } else {
                                                current.scriptModes + (packageName to selectedMode)
                                            },
                                    )
                                }
                            } catch (error: Exception) {
                                AppLogger.e(
                                    "PackageManagerScreen",
                                    "Failed to save script proxy rule for $packageName",
                                    error,
                                )
                                snackbarHostState.showSnackbar("脚本规则保存失败")
                            }
                        }
                    },
                )
            }
        }
    }
}

internal fun packageManagerTabTone(tab: PackageTab): KiyoriSemanticTone =
    when (tab) {
        PackageTab.PLUGINS -> KiyoriSemanticTone.PURPLE
        PackageTab.PACKAGES -> KiyoriSemanticTone.CYAN
        PackageTab.SKILLS -> KiyoriSemanticTone.ORANGE
        PackageTab.MCP -> KiyoriSemanticTone.BLUE
    }

@Composable
private fun PackageManagerTabLabel(
    tab: PackageTab,
    title: String,
    icon: ImageVector,
    selected: Boolean,
) {
    val tone = packageManagerTabTone(tab)
    val colors = tone.resolveColors()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        KiyoriSemanticIconBadge(
            imageVector = icon,
            tone = tone,
            contentDescription = null,
            containerSize = 28.dp,
            iconSize = 15.dp,
            shape = KiyoriUiShapes.small,
            enabled = true,
            toneIsAuthoritative = true,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            softWrap = false,
            color =
                if (selected) {
                    colors.icon
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
        )
    }
}
