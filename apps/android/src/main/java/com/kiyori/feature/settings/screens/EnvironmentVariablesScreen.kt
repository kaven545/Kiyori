package com.kiyori.feature.settings.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.EnvVarScope
import com.kiyori.ui.components.settings.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.ui.components.settings.LocalOpenKiyoriNetworkProxy
import com.kiyori.ui.components.settings.hub.KiyoriHubRowDivider
import com.kiyori.ui.components.settings.hub.KiyoriHubSettingsRow
import com.kiyori.ui.components.settings.hub.KiyoriHubSettingsSection
import com.kiyori.ui.components.settings.KiyoriSpotFocusScope
import com.kiyori.ui.components.settings.kiyoriSpotAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.ui.components.settings.workspace.AssistantSearch
import com.kiyori.data.preferences.EnvPreferences
import com.kiyori.data.preferences.ToolPkgHostEnvironmentRepository
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.extensions.screens.EnvironmentCommitFailureKind
import com.kiyori.feature.extensions.screens.EnvironmentCommitResult
import com.kiyori.feature.extensions.screens.PackageEnvironmentVariableGroup
import com.kiyori.feature.extensions.screens.PackageEnvironmentVariableItem
import com.kiyori.feature.extensions.screens.PackageEnvironmentVariableKey
import com.kiyori.feature.extensions.screens.applyCommittedEditsToBaseline
import com.kiyori.feature.extensions.screens.buildPackageEnvironmentCategories
import com.kiyori.feature.extensions.screens.commitDualStoreEnvironmentEdits
import com.kiyori.feature.extensions.screens.countConfiguredMultiKeys
import com.kiyori.feature.extensions.screens.distinctPackageEnvironmentVariableKeys
import com.kiyori.feature.extensions.screens.filterPackageEnvironmentVariableGroups
import com.kiyori.feature.extensions.screens.initialExpandedPackageNames
import com.kiyori.feature.extensions.screens.normalizePackageEnvironmentCategoryLabel
import com.kiyori.feature.extensions.screens.packageEnvironmentCategoryKey
import com.kiyori.feature.extensions.screens.packageEnvironmentEdits
import com.kiyori.feature.extensions.screens.sortPackageEnvironmentVariableGroups
import com.kiyori.ui.components.settings.workspace.AssistantInlineBanner
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 环境变量独立设置页（对齐定稿 §4.3）：
 * - 统一管理所有扩展声明的 GLOBAL（EnvPreferences）与 PACKAGE（ToolPkgHostEnvironmentRepository）变量；
 * - 跨存储顺序提交支持部分保存回执、冲突提示、仅重试未保存项与重新加载最新值；
 * - 搜索仅匹配扩展名、变量名与说明，不索引变量值；凭据明文态在 ON_PAUSE 与分类切换时强制重遮罩。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EnvironmentVariablesScreen(
    onOpenExtensions: () -> Unit,
    initialAnchor: KiyoriSettingsAnchor? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val openNetworkProxy = LocalOpenKiyoriNetworkProxy.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = LocalKiyoriSettingsColors.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    val toolHandler = remember(context) { AIToolHandler.getInstance(context.applicationContext) }
    val packageManager = remember(context) { PackageManager.getInstance(context.applicationContext, toolHandler) }
    val envPreferences = remember(context) { EnvPreferences.getInstance(context.applicationContext) }
    val hostEnvRepo = remember(context) { ToolPkgHostEnvironmentRepository.getInstance(context.applicationContext) }

    var isLoading by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }
    var groups by remember { mutableStateOf<List<PackageEnvironmentVariableGroup>>(emptyList()) }
    var baselineValues by remember { mutableStateOf<Map<PackageEnvironmentVariableKey, String>>(emptyMap()) }
    var draftValues by remember { mutableStateOf<Map<PackageEnvironmentVariableKey, String>>(emptyMap()) }
    var expandedPackages by remember { mutableStateOf<Set<String>>(emptySet()) }
    var revealedKeys by remember { mutableStateOf<Set<PackageEnvironmentVariableKey>>(emptySet()) }
    var selectedCategoryKey by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }

    var statusBanner by remember { mutableStateOf<String?>(null) }
    var statusTone by remember { mutableStateOf(KiyoriSemanticTone.BLUE) }
    var hasUnsavedConflict by remember { mutableStateOf(false) }
    var partialRetryAvailable by remember { mutableStateOf(false) }

    suspend fun loadLatestSnapshot(preserveUnsavedDrafts: Boolean = false) {
        isLoading = true
        try {
            val (loadedGroups, loadedValues) = withContext(Dispatchers.IO) {
                val packages = packageManager.getAvailablePackages().values.filter { it.env.isNotEmpty() }
                val builtGroups = sortPackageEnvironmentVariableGroups(
                    packages.map { toolPackage ->
                        val categoryLabel = normalizePackageEnvironmentCategoryLabel(toolPackage.category)
                        PackageEnvironmentVariableGroup(
                            packageName = toolPackage.name,
                            displayName = toolPackage.displayName.resolve(context).ifBlank { toolPackage.name },
                            categoryKey = packageEnvironmentCategoryKey(categoryLabel),
                            categoryLabel = categoryLabel,
                            variables = toolPackage.env.map { envVar ->
                                val key = when (envVar.scope) {
                                    EnvVarScope.GLOBAL -> PackageEnvironmentVariableKey.global(envVar.name)
                                    EnvVarScope.PACKAGE -> PackageEnvironmentVariableKey.packageScoped(
                                        packageName = toolPackage.name,
                                        variableName = envVar.name,
                                    )
                                }
                                PackageEnvironmentVariableItem(
                                    key = key,
                                    name = envVar.name,
                                    description = envVar.description.resolve(context),
                                    required = envVar.required,
                                    defaultValue = envVar.defaultValue,
                                    sensitive = envVar.sensitive,
                                    consumer = envVar.consumer,
                                    inputType = envVar.inputType,
                                    allowedValues = envVar.allowedValues,
                                )
                            },
                        )
                    }
                )
                val keys = distinctPackageEnvironmentVariableKeys(builtGroups)
                val values = keys.associateWith { key ->
                    when (key.scope) {
                        EnvVarScope.GLOBAL -> envPreferences.getEnv(key.variableName).orEmpty()
                        EnvVarScope.PACKAGE -> hostEnvRepo.getValue(
                            containerPackageName = requireNotNull(key.ownerPackageName),
                            variableName = key.variableName,
                        ).orEmpty()
                    }
                }
                builtGroups to values
            }
            groups = loadedGroups
            baselineValues = loadedValues
            if (!preserveUnsavedDrafts) {
                draftValues = loadedValues
            }
            val initialExpanded = initialExpandedPackageNames(loadedGroups, loadedValues)
            expandedPackages = if (initialAnchor == KiyoriSettingsAnchor.ENV_SEARCH_GROUP) {
                val searchGroupNames = loadedGroups
                    .filter { g ->
                        g.packageName.contains("search", ignoreCase = true) ||
                            g.displayName.contains("搜索", ignoreCase = true) ||
                            g.categoryLabel.contains("搜索", ignoreCase = true)
                    }
                    .mapTo(linkedSetOf()) { it.packageName }
                if (searchGroupNames.isNotEmpty()) searchGroupNames else initialExpanded
            } else {
                initialExpanded
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            statusBanner = "加载环境变量声明失败，请重试。"
            statusTone = KiyoriSemanticTone.RED
        } finally {
            isLoading = false
        }
    }

    LaunchedEffect(Unit) {
        loadLatestSnapshot(preserveUnsavedDrafts = false)
    }

    // ON_PAUSE、离场与切换分类时强制重遮罩所有敏感字段。
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                revealedKeys = emptySet()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            revealedKeys = emptySet()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    LaunchedEffect(selectedCategoryKey) {
        revealedKeys = emptySet()
    }

    val categories = remember(groups) { buildPackageEnvironmentCategories(groups) }
    val filteredGroups = remember(groups, selectedCategoryKey, query) {
        filterPackageEnvironmentVariableGroups(groups, selectedCategoryKey, query)
    }
    val envAnchorTargetPackage = remember(filteredGroups, initialAnchor) {
        if (initialAnchor != KiyoriSettingsAnchor.ENV_SEARCH_GROUP) {
            null
        } else {
            filteredGroups.firstOrNull { g ->
                g.packageName.contains("search", ignoreCase = true) ||
                    g.displayName.contains("搜索", ignoreCase = true) ||
                    g.categoryLabel.contains("搜索", ignoreCase = true)
            }?.packageName ?: filteredGroups.firstOrNull()?.packageName
        }
    }
    var anchorScrolled by rememberSaveable(initialAnchor) { mutableStateOf(false) }
    LaunchedEffect(initialAnchor, anchorScrolled, isLoading, filteredGroups, envAnchorTargetPackage, statusBanner) {
        if (!anchorScrolled && initialAnchor == KiyoriSettingsAnchor.ENV_SEARCH_GROUP && !isLoading) {
            val targetIdx = envAnchorTargetPackage?.let { pkg ->
                filteredGroups.indexOfFirst { it.packageName == pkg }
            } ?: -1
            if (targetIdx >= 0) {
                anchorScrolled = true
                val headerOffset = if (!statusBanner.isNullOrBlank()) 2 else 1
                listState.animateScrollToItem(headerOffset + targetIdx)
            }
        }
    }
    val pendingEdits = remember(baselineValues, draftValues) {
        packageEnvironmentEdits(baselineValues, draftValues)
    }
    val hasChanges = pendingEdits.isNotEmpty()

    var pendingExitAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun guardExit(action: () -> Unit) {
        if (hasChanges && !isSaving) {
            pendingExitAction = action
        } else if (!isSaving) {
            action()
        }
    }
    BackHandler(enabled = hasChanges || isSaving) {
        guardExit(navigation.onClick)
    }

    fun performSave() {
        if (isSaving || pendingEdits.isEmpty()) return
        isSaving = true
        statusBanner = null
        hasUnsavedConflict = false
        partialRetryAvailable = false
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                commitDualStoreEnvironmentEdits(
                    edits = pendingEdits,
                    commitGlobal = { envPreferences.compareAndSetEnvs(it) },
                    commitPackage = { hostEnvRepo.compareAndSetValues(it) },
                )
            }
            when (result) {
                is EnvironmentCommitResult.AllSaved -> {
                    baselineValues = applyCommittedEditsToBaseline(baselineValues, result.savedEdits)
                    statusBanner = null
                    hasUnsavedConflict = false
                    partialRetryAvailable = false
                    snackbarHostState.showSnackbar("环境变量已保存")
                }

                is EnvironmentCommitResult.PartialFailure -> {
                    baselineValues = applyCommittedEditsToBaseline(baselineValues, result.savedEdits)
                    hasUnsavedConflict = result.failureKind == EnvironmentCommitFailureKind.CONFLICT
                    partialRetryAvailable = true
                    statusTone = KiyoriSemanticTone.ORANGE
                    statusBanner = if (result.failureKind == EnvironmentCommitFailureKind.CONFLICT) {
                        "全局变量已保存，包级变量未保存。包级变量在别处有变化，请检查后重试或重新加载最新值。"
                    } else {
                        "全局变量已保存，包级变量写入失败。草稿已保留，可直接重试未保存项。"
                    }
                }

                is EnvironmentCommitResult.Failed -> {
                    hasUnsavedConflict = result.failureKind == EnvironmentCommitFailureKind.CONFLICT
                    partialRetryAvailable = true
                    statusTone = KiyoriSemanticTone.RED
                    val scopeLabel = if (result.failedScope == EnvVarScope.GLOBAL) "全局变量" else "包级变量"
                    statusBanner = if (result.failureKind == EnvironmentCommitFailureKind.CONFLICT) {
                        "${scopeLabel}在别处有变化，当前改动未保存。请重新加载最新值后再修改。"
                    } else {
                        "${scopeLabel}保存失败，草稿已保留，请重试。"
                    }
                }
            }
            isSaving = false
        }
    }

    KiyoriSpotFocusScope(targetAnchor = initialAnchor) {
    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.agent_row_env_vars),
        onBack = { guardExit(navigation.onClick) },
        navigationIcon = navigation.icon,
        snackbarHostState = snackbarHostState,
        listState = listState,
        modifier = modifier,
    ) {
        item(key = "env_search_and_proxy") {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AssistantSearch(
                    query = query,
                    placeholder = "搜索扩展名或变量名（不搜索值）",
                    onChange = { query = it },
                )
                if (categories.size > 1) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        com.kiyori.ui.components.KiyoriCapsuleChip(
                            label = "全部 (${groups.size})",
                            selected = selectedCategoryKey == null,
                            onClick = { selectedCategoryKey = null },
                        )
                        categories.forEach { category ->
                            com.kiyori.ui.components.KiyoriCapsuleChip(
                                label = "${category.label} (${category.packageCount})",
                                selected = selectedCategoryKey == category.key,
                                onClick = {
                                    selectedCategoryKey = if (selectedCategoryKey == category.key) null else category.key
                                },
                            )
                        }
                    }
                }
            }
        }

        if (!statusBanner.isNullOrBlank()) {
            item(key = "env_status_banner") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AssistantInlineBanner(message = statusBanner.orEmpty(), tone = statusTone)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (partialRetryAvailable && !hasUnsavedConflict && hasChanges) {
                            OutlinedButton(
                                enabled = !isSaving,
                                onClick = ::performSave,
                                shape = KiyoriUiShapes.control,
                            ) {
                                Text("重试未保存项")
                            }
                        }
                        if (hasUnsavedConflict) {
                            OutlinedButton(
                                enabled = !isSaving,
                                onClick = {
                                    scope.launch {
                                        statusBanner = null
                                        hasUnsavedConflict = false
                                        partialRetryAvailable = false
                                        loadLatestSnapshot(preserveUnsavedDrafts = false)
                                    }
                                },
                                shape = KiyoriUiShapes.control,
                            ) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null)
                                Spacer(Modifier.padding(horizontal = 3.dp))
                                Text("加载最新值")
                            }
                        }
                    }
                }
            }
        }

        if (isLoading) {
            item(key = "env_loading") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator()
                }
            }
        } else if (groups.isEmpty()) {
            item(key = "env_empty") {
                KiyoriHubSettingsSection(
                    title = "未发现声明环境变量的扩展",
                    footer = "安装并启用需要 API Key 或自定义参数的扩展后，对应变量会自动出现在此处。",
                ) {
                    KiyoriHubSettingsRow(
                        title = "前往扩展管理",
                        subtitle = "安装或启用脚本、插件与搜索工具包",
                        icon = Icons.Outlined.VpnKey,
                        tinted = false,
                        onClick = { guardExit(onOpenExtensions) },
                    )
                }
            }
        } else if (filteredGroups.isEmpty()) {
            item(key = "env_no_match") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "没有匹配的环境变量",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.primaryText,
                    )
                    TextButton(onClick = {
                        query = ""
                        selectedCategoryKey = null
                    }) {
                        Text("清除筛选")
                    }
                }
            }
        } else {
            filteredGroups.forEach { group ->
                val expanded = group.packageName in expandedPackages || query.isNotBlank()
                val configuredCount = group.variables.count { !draftValues[it.key].isNullOrBlank() }
                val missingRequired = group.variables.count { it.required && draftValues[it.key].isNullOrBlank() }
                val isSpotAnchorTarget = group.packageName == envAnchorTargetPackage
                item(key = "env_group_${group.packageName}") {
                    KiyoriHubSettingsSection(
                        title = "${group.displayName} · ${group.categoryLabel}",
                        modifier = if (isSpotAnchorTarget) {
                            Modifier.kiyoriSpotAnchor(
                                anchor = KiyoriSettingsAnchor.ENV_SEARCH_GROUP,
                                onRevealExpand = {
                                    expandedPackages = expandedPackages + group.packageName
                                },
                            )
                        } else {
                            Modifier
                        },
                    ) {
                        KiyoriHubSettingsRow(
                            title = group.displayName,
                            subtitle = if (missingRequired > 0) {
                                "已填写 $configuredCount/${group.variables.size} · 缺少 $missingRequired 项必填"
                            } else {
                                "已填写 $configuredCount/${group.variables.size}"
                            },
                            icon = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            tinted = false,
                            trailing = {},
                            onClick = {
                                expandedPackages = expandedPackages.toMutableSet().apply {
                                    if (!add(group.packageName)) remove(group.packageName)
                                }
                            },
                        )
                        if (expanded) {
                            group.variables.forEach { variable ->
                                KiyoriHubRowDivider(hasLeadingIcon = false)
                                val currentVal = draftValues[variable.key].orEmpty()
                                val isDirtyField = pendingEdits.containsKey(variable.key)
                                val isRevealed = variable.key in revealedKeys
                                val scopeTag = if (variable.key.scope == EnvVarScope.GLOBAL) "全局" else "包内隔离"
                                val multiKeyCount = countConfiguredMultiKeys(variable.name, currentVal)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = buildString {
                                                append(variable.name)
                                                if (variable.required) append(" *")
                                                if (isDirtyField) append(" · 未保存")
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = if (isDirtyField) MaterialTheme.colorScheme.primary else colors.primaryText,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = scopeTag,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.secondaryText,
                                        )
                                    }
                                    if (variable.description.isNotBlank()) {
                                        Text(
                                            text = variable.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryText,
                                        )
                                    }
                                    KiyoriOutlinedTextField(
                                        value = currentVal,
                                        onValueChange = { next ->
                                            if (!isSaving) {
                                                draftValues = draftValues.toMutableMap().apply {
                                                    put(variable.key, next)
                                                }
                                            }
                                        },
                                        placeholder = variable.defaultValue?.takeIf { it.isNotBlank() }?.let { def ->
                                            { Text("默认：$def") }
                                        },
                                        singleLine = true,
                                        visualTransformation = if (variable.sensitive && !isRevealed) {
                                            PasswordVisualTransformation()
                                        } else {
                                            VisualTransformation.None
                                        },
                                        trailingIcon = if (variable.sensitive) {
                                            {
                                                IconButton(onClick = {
                                                    revealedKeys = revealedKeys.toMutableSet().apply {
                                                        if (!add(variable.key)) remove(variable.key)
                                                    }
                                                }) {
                                                    Icon(
                                                        imageVector = if (isRevealed) {
                                                            Icons.Outlined.VisibilityOff
                                                        } else {
                                                            Icons.Outlined.Visibility
                                                        },
                                                        contentDescription = if (isRevealed) "隐藏内容" else "显示内容",
                                                    )
                                                }
                                            }
                                        } else null,
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = kiyoriSettingsOutlinedTextFieldColors(),
                                    )
                                    if (multiKeyCount != null && multiKeyCount > 0) {
                                        Text(
                                            text = "已识别 $multiKeyCount 个逗号分隔密钥",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.secondaryText,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item(key = "env_network_proxy") {
            KiyoriHubSettingsSection(
                title = "网络与保存",
                footer = "需要为扩展或搜索服务配置代理时，可跳转到全局网络代理设置，返回后自动回到此页。",
            ) {
                KiyoriHubSettingsRow(
                    title = "网络代理",
                    subtitle = "管理全局或扩展网络代理规则",
                    icon = Icons.Outlined.Public,
                    tinted = false,
                    onClick = { guardExit(openNetworkProxy) },
                )
            }
        }

        if (groups.isNotEmpty()) {
            item(key = "env_save_bar") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Button(
                        enabled = hasChanges && !isSaving,
                        onClick = ::performSave,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.Save, contentDescription = null)
                        Spacer(Modifier.padding(horizontal = 4.dp))
                        Text(
                            when {
                                isSaving -> "正在保存…"
                                hasChanges -> "保存更改（${pendingEdits.size} 项）"
                                else -> "已全部保存"
                            }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
    }

    pendingExitAction?.let { action ->
        KiyoriConfirmDialog(
            title = stringResource(R.string.pkg_env_discard_title),
            message = stringResource(R.string.pkg_env_discard_message),
            confirmText = stringResource(R.string.pkg_env_discard),
            dismissText = stringResource(R.string.cancel),
            onConfirm = {
                pendingExitAction = null
                action()
            },
            onDismiss = { pendingExitAction = null },
        )
    }
}
