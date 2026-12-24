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
import com.kiyori.feature.extensions.dialogs.CreateScriptDialog
import com.kiyori.feature.extensions.dialogs.PackageDetailsDialog
import com.kiyori.feature.extensions.dialogs.ScriptExecutionDialog
import com.kiyori.feature.extensions.lists.PackagesList
import com.kiyori.feature.extensions.market.MarketInstallStateStore
import com.kiyori.feature.extensions.market.PluginCreationIntent
import com.kiyori.platform.network.KiyoriNetworkOverrideMode
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import com.kiyori.platform.network.KiyoriNetworkProxyStoreState
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.ui.components.CustomScaffold
import com.kiyori.ui.components.ErrorDialog
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.LocalIsCurrentScreen
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private data class ExternalPackageImportResult(
    val message: String,
    val availablePackages: Map<String, ToolPackage>,
    val allAvailablePackages: Map<String, ToolPackage>,
    val pluginContainers: Map<String, PackageManager.ToolPkgContainerDetails>,
    val importedPackages: List<String>,
    val packageLoadErrors: Map<String, String>,
    val packageLoadErrorInfos: List<PackageManager.PackageLoadErrorInfo>,
    val newPackageLoadErrors: Map<String, String>
)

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
            allAvailablePackages = packageManager.getAvailablePackages(),
            pluginContainers =
                packageManager
                    .getToolPkgPluginContainerDetails(context)
                    .associateBy { it.packageName },
            importedPackages = packageManager.getEnabledPackageNames(),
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
    var isLoading by remember { mutableStateOf(true) }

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
    LaunchedEffect(scriptCategories, isLoading) {
        // 首次异步加载期间保留 rememberSaveable 恢复的分类。
        if (!isLoading) selectedScriptCategoryKey = effectiveScriptCategoryKey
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
    LaunchedEffect(pluginCategories, isLoading) {
        if (!isLoading) selectedPluginCategoryKey = effectivePluginCategoryKey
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
    var importErrorMessage by remember { mutableStateOf<String?>(null) }
    var pluginOrder by remember { mutableStateOf<List<String>>(emptyList()) }
    val pluginOrderSaveMutex = remember { Mutex() }
    var skillOrder by remember { mutableStateOf<List<String>>(emptyList()) }
    var showCreateScriptDialog by remember { mutableStateOf(false) }
    var pendingScriptProxyPackageName by remember { mutableStateOf<String?>(null) }
    var createScriptRequirement by rememberSaveable { mutableStateOf("") }
    val packageSnapshotMutex = remember { Mutex() }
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

    suspend fun refreshPackageManagerSnapshot(
        showSuccessMessage: Boolean,
        showFailureMessage: Boolean,
    ): Boolean =
        packageSnapshotMutex.withLock {
            isLoading = true
            try {
                applyPackageManagerSnapshot(
                    loadPackageManagerSnapshot(
                        context = context,
                        packageManager = packageManager,
                    )
                )
                if (showSuccessMessage) {
                    snackbarHostState.showSnackbar(
                        resources.getString(R.string.package_manager_refresh_success)
                    )
                }
                true
            } catch (e: Exception) {
                AppLogger.e("PackageManagerScreen", "Failed to refresh package snapshot", e)
                if (showFailureMessage) {
                    snackbarHostState.showSnackbar(
                        resources.getString(
                            R.string.package_manager_refresh_failed,
                            e.message ?: resources.getString(R.string.unknown_error),
                        )
                    )
                }
                false
            } finally {
                isLoading = false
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

    // File picker launcher for importing external packages
    val packageFilePicker =
        rememberLauncherForActivityResult(contract = ActivityResultContracts.GetContent()) { uri ->
            uri?.let {
                scope.launch {
                    try {
                        val fileName: String? =
                            withContext(Dispatchers.IO) {
                                var name: String? = null
                                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                                    val nameIndex = cursor.getColumnIndex("_display_name")
                                    if (cursor.moveToFirst() && nameIndex >= 0) {
                                        name = cursor.getString(nameIndex)
                                    }
                                }
                                name
                            }

                        if (fileName == null) {
                            snackbarHostState.showSnackbar(resources.getString(R.string.no_filename))
                            return@launch
                        }

                        // 根据当前选中的标签页处理不同类型的文件
                        when (selectedTab) {
                            PackageTab.PLUGINS,
                            PackageTab.PACKAGES -> {
                                val fileNameNonNull = fileName
                                val lowerFileName = fileNameNonNull.lowercase()
                                val supported =
                                    when (selectedTab) {
                                        PackageTab.PLUGINS ->
                                            lowerFileName.endsWith(".toolpkg")
                                        PackageTab.PACKAGES ->
                                            lowerFileName.endsWith(".js") ||
                                                lowerFileName.endsWith(".ts") ||
                                                lowerFileName.endsWith(".hjson")
                                        else -> false
                                    }
                                if (!supported) {
                                    snackbarHostState.showSnackbar(
                                        message =
                                            resources.getString(
                                                if (selectedTab == PackageTab.PLUGINS) {
                                                    R.string.plugin_toolpkg_only
                                                } else {
                                                    R.string.package_script_only
                                                }
                                            )
                                    )
                                    return@launch
                                }

                                isLoading = true
                                val loadResult =
                                    withContext(Dispatchers.IO) {
                                        val inputStream = context.contentResolver.openInputStream(uri)
                                        val tempFile = File(context.cacheDir, fileNameNonNull)
                                        try {
                                            inputStream?.use { input ->
                                                tempFile.outputStream().use { output -> input.copyTo(output) }
                                            }

                                            val errorsBeforeImport = packageManager.getPackageLoadErrors()
                                            val importMessage = packageManager.addPackageFileFromExternalStorage(tempFile.absolutePath)

                                            val available = packageManager.getExecutableAvailablePackages(forceRefresh = true)
                                            val allAvailable = packageManager.getAvailablePackages()
                                            val plugins =
                                                packageManager
                                                    .getToolPkgPluginContainerDetails(context)
                                                    .associateBy { it.packageName }
                                            val imported = packageManager.getEnabledPackageNames()
                                            val errors = packageManager.getPackageLoadErrors()
                                            val errorInfos = packageManager.getPackageLoadErrorInfos()
                                            val newErrors =
                                                errors.filter { (key, value) -> errorsBeforeImport[key] != value }

                                            ExternalPackageImportResult(
                                                message = importMessage,
                                                availablePackages = available,
                                                allAvailablePackages = allAvailable,
                                                pluginContainers = plugins,
                                                importedPackages = imported,
                                                packageLoadErrors = errors,
                                                packageLoadErrorInfos = errorInfos,
                                                newPackageLoadErrors = newErrors
                                            )
                                        } finally {
                                            if (tempFile.exists()) {
                                                tempFile.delete()
                                            }
                                        }
                                    }

                                availablePackages.value = loadResult.availablePackages
                                allAvailablePackages.value = loadResult.allAvailablePackages
                                pluginContainers.value = loadResult.pluginContainers
                                importedPackages.value = loadResult.importedPackages
                                packageLoadErrors.value = loadResult.packageLoadErrors
                                packageLoadErrorInfos.value = loadResult.packageLoadErrorInfos
                                visibleImportedPackages.value = importedPackages.value.toList()
                                isLoading = false

                                val importSucceeded =
                                    loadResult.message.startsWith(
                                        prefix = "Successfully imported",
                                        ignoreCase = true
                                    )

                                if (importSucceeded) {
                                    snackbarHostState.showSnackbar(
                                        message =
                                            resources.getString(
                                                if (selectedTab == PackageTab.PLUGINS) {
                                                    R.string.external_plugin_imported
                                                } else {
                                                    R.string.external_package_imported
                                                }
                                            )
                                    )
                                } else {
                                    importErrorMessage =
                                        buildString {
                                            append(loadResult.message)
                                            if (loadResult.newPackageLoadErrors.isNotEmpty()) {
                                                append("\n\n")
                                                append(
                                                    loadResult.newPackageLoadErrors
                                                        .toSortedMap()
                                                        .entries
                                                        .joinToString(separator = "\n\n") { (packageName, errorText) ->
                                                            "$packageName:\n$errorText"
                                                        }
                                                )
                                            }
                                        }
                                }
                            }
                            else -> {
                                snackbarHostState.showSnackbar(resources.getString(R.string.current_tab_not_support_import))
                            }
                        }
                    } catch (e: Exception) {
                        isLoading = false
                        AppLogger.e("PackageManagerScreen", "Failed to import file", e)
                        importErrorMessage =
                            resources.getString(
                                R.string.import_failed,
                                e.message ?: resources.getString(R.string.unknown_error)
                            ) + "\n\n" + e.stackTraceToString()
                    }
                }
            }

        }

    // Load packages
    LaunchedEffect(Unit) {
        if (
            refreshPackageManagerSnapshot(
                showSuccessMessage = false,
                showFailureMessage = false,
            )
        ) {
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
        onImportClick = { packageFilePicker.launch("*/*") },
        onCreateScriptClick = {
            showCreateScriptDialog = true
        },
        onRefreshClick = {
            scope.launch {
                refreshPackageManagerSnapshot(
                    showSuccessMessage = true,
                    showFailureMessage = true,
                )
            }
        },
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
                            HorizontalDivider()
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

            importErrorMessage?.let { errorMessage ->
                ErrorDialog(
                    errorMessage = errorMessage,
                    onDismiss = { importErrorMessage = null }
                )
            }

            if (showCreateScriptDialog) {
                CreateScriptDialog(
                    requirement = createScriptRequirement,
                    onRequirementChange = { createScriptRequirement = it },
                    onDismiss = { showCreateScriptDialog = false },
                    onConfirm = {
                        val requirement = createScriptRequirement.trim()
                        if (requirement.isBlank()) {
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    resources.getString(R.string.create_script_requirement_empty)
                                )
                            }
                        } else {
                            showCreateScriptDialog = false
                            createScriptRequirement = ""
                            onStartPluginCreation(PluginCreationIntent.Fresh(requirement))
                        }
                    }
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
