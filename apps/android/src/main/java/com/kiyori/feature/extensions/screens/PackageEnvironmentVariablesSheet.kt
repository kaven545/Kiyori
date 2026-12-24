package com.kiyori.feature.extensions.screens

import android.graphics.Color as AndroidColor
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.graphics.drawable.toDrawable
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.EnvVarInputType
import com.ai.assistance.operit.core.tools.EnvVarScope
import com.ai.assistance.operit.core.tools.ToolPackage
import com.kiyori.app.ai.shell.BilibiliLoginDialog
import com.kiyori.data.preferences.EnvironmentEditConflictException
import com.kiyori.data.preferences.EnvironmentValueEdit
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.accounts.bilibili.BilibiliAccountRepository
import com.kiyori.platform.accounts.bilibili.accountErrorMessage
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriDraggableBottomDrawer
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun PackageEnvironmentVariablesSheet(
    packages: List<ToolPackage>,
    currentValues: Map<PackageEnvironmentVariableKey, String>,
    onOpenNetworkProxy: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: suspend (Map<PackageEnvironmentVariableKey, EnvironmentValueEdit>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 配置目录刷新不能改变本次表单的字段或覆盖草稿，提交时由原仓储核对原值。
    val editingPackages = remember { packages.toList() }
    val groups =
        sortPackageEnvironmentVariableGroups(
            editingPackages.map { toolPackage ->
                val categoryLabel =
                    normalizePackageEnvironmentCategoryLabel(toolPackage.category)
                PackageEnvironmentVariableGroup(
                    packageName = toolPackage.name,
                    displayName = toolPackage.displayName.resolve(context).ifBlank { toolPackage.name },
                    categoryKey = packageEnvironmentCategoryKey(categoryLabel),
                    categoryLabel = categoryLabel,
                    variables =
                        toolPackage.env.map { envVar ->
                            val key =
                                when (envVar.scope) {
                                    EnvVarScope.GLOBAL ->
                                        PackageEnvironmentVariableKey.global(envVar.name)
                                    EnvVarScope.PACKAGE ->
                                        PackageEnvironmentVariableKey.packageScoped(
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
            },
        )

    val variableKeys = remember(groups) { distinctPackageEnvironmentVariableKeys(groups) }
    val originalValues = remember { variableKeys.associateWith { currentValues[it].orEmpty() } }
    var editableValues by remember { mutableStateOf(originalValues) }
    var isSaving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<Int?>(null) }
    var pendingExit by remember { mutableStateOf<(() -> Unit)?>(null) }
    val hasChanges = packageEnvironmentEdits(originalValues, editableValues).isNotEmpty()
    var selectedCategoryKey by rememberSaveable {
        mutableStateOf<String?>(null)
    }
    var query by rememberSaveable { mutableStateOf("") }
    var expandedPackageNames by
        remember {
            mutableStateOf(initialExpandedPackageNames(groups, currentValues))
        }
    var drawerVisible by remember { mutableStateOf(true) }

    val categories = remember(groups) { buildPackageEnvironmentCategories(groups) }
    val filteredGroups =
        remember(groups, selectedCategoryKey, query) {
            filterPackageEnvironmentVariableGroups(
                groups = groups,
                selectedCategoryKey = selectedCategoryKey,
                query = query,
            )
        }

    LaunchedEffect(categories, selectedCategoryKey) {
        if (
            selectedCategoryKey != null &&
                categories.none { category -> category.key == selectedCategoryKey }
        ) {
            selectedCategoryKey = null
        }
    }

    val close = { drawerVisible = false }
    val confirmClose: () -> Boolean = {
        when {
            isSaving -> false
            hasChanges -> { pendingExit = close; false }
            else -> true
        }
    }
    val requestClose: () -> Unit = { if (drawerVisible && confirmClose()) close() }
    Dialog(
        onDismissRequest = requestClose,
        properties =
            DialogProperties(
                dismissOnBackPress = true,
                dismissOnClickOutside = false,
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            // 遮罩和动画由共享抽屉唯一持有；关闭 Dialog 默认 dim，避免两层暗化导致视觉漂移。
            dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            dialogWindow?.setBackgroundDrawable(AndroidColor.TRANSPARENT.toDrawable())
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            KiyoriDraggableBottomDrawer(
                isVisible = drawerVisible,
                partialVisibleFraction =
                    resolvePackageEnvironmentDrawerPartialVisibleFraction(
                        widthDp = maxWidth.value,
                        heightDp = maxHeight.value,
                    ),
                onDismissRequest = requestClose,
                onHidden = onDismiss,
                gesturesEnabled = !isSaving,
                confirmDismiss = confirmClose,
            ) {
                PackageEnvironmentVariablesSheetContent(
                    groups = groups,
                    filteredGroups = filteredGroups,
                    categories = categories,
                    selectedCategoryKey = selectedCategoryKey,
                    query = query,
                    editableValues = editableValues,
                    isSaving = isSaving,
                    hasChanges = hasChanges,
                    saveError = saveError,
                    expandedPackageNames = expandedPackageNames,
                    onCategorySelected = { categoryKey -> selectedCategoryKey = categoryKey },
                    onQueryChange = { newQuery -> query = newQuery },
                    onClearQuery = { query = "" },
                    onTogglePackage = { packageName ->
                        expandedPackageNames =
                            expandedPackageNames.toMutableSet().apply {
                                if (!add(packageName)) {
                                    remove(packageName)
                                }
                            }
                    },
                    onValueChange = { variableKey, value ->
                        if (!isSaving) editableValues =
                            editableValues.toMutableMap().apply {
                                this[variableKey] = value
                            }
                    },
                    onCancel = requestClose,
                    onOpenNetworkProxy = {
                        if (!isSaving) {
                            val navigate = { close(); onOpenNetworkProxy() }
                            if (hasChanges) pendingExit = navigate else navigate()
                        }
                    },
                    onSave = {
                        if (!isSaving && hasChanges) {
                            val edits = packageEnvironmentEdits(originalValues, editableValues)
                            isSaving = true
                            saveError = null
                            scope.launch {
                                try {
                                    onConfirm(edits)
                                    close()
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: EnvironmentEditConflictException) {
                                    saveError = R.string.pkg_env_save_conflict
                                } catch (_: Exception) {
                                    // 配置异常可能含凭据；界面只呈现固定分类，不输出原始异常。
                                    saveError = R.string.pkg_env_save_failed
                                } finally {
                                    isSaving = false
                                }
                            }
                        }
                    },
                )
            }
        }
    }
    if (pendingExit != null) {
        KiyoriAlertDialog(
            onDismissRequest = { pendingExit = null },
            title = { Text(stringResource(R.string.pkg_env_discard_title)) },
            text = { Text(stringResource(R.string.pkg_env_discard_message)) },
            confirmButton = {
                KiyoriDialogConfirmButton(
                    text = stringResource(R.string.pkg_env_discard),
                    onClick = { val exit = pendingExit; pendingExit = null; exit?.invoke() },
                    destructive = true,
                )
            },
            dismissButton = {
                KiyoriDialogDismissButton(
                    text = stringResource(R.string.pkg_cancel),
                    onClick = { pendingExit = null },
                )
            },
        )
    }
}

@Composable
private fun PackageEnvironmentVariablesSheetContent(
    groups: List<PackageEnvironmentVariableGroup>,
    filteredGroups: List<PackageEnvironmentVariableGroup>,
    categories: List<PackageEnvironmentVariableCategory>,
    selectedCategoryKey: String?,
    query: String,
    editableValues: Map<PackageEnvironmentVariableKey, String>,
    isSaving: Boolean,
    hasChanges: Boolean,
    saveError: Int?,
    expandedPackageNames: Set<String>,
    onCategorySelected: (String?) -> Unit,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onTogglePackage: (String) -> Unit,
    onValueChange: (PackageEnvironmentVariableKey, String) -> Unit,
    onOpenNetworkProxy: () -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
) {
    val variableKeys = remember(groups) { distinctPackageEnvironmentVariableKeys(groups) }
    val requiredVariableKeys =
        remember(groups) {
            groups
                .asSequence()
                .flatMap { group -> group.variables.asSequence() }
                .filter { variable -> variable.required }
                .map { variable -> variable.key }
                .distinct()
                .toList()
        }
    val missingRequiredVariableCount =
        requiredVariableKeys.count { variableKey ->
            editableValues[variableKey].isNullOrBlank()
        }

    val mist = kiyoriMistBackdropColors()
    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        PackageEnvironmentVariablesHeader(
            packageCount = groups.size,
            variableCount = variableKeys.size,
            missingRequiredVariableCount = missingRequiredVariableCount,
            onClose = onCancel,
        )
        PackageEnvironmentSearchField(
            value = query,
            onValueChange = onQueryChange,
            onClear = onClearQuery,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        PackageCategoryFilterRow(
            allPackageCount = groups.size,
            categories = categories.map { PackageCategoryFilterOption(it.key, it.label, it.packageCount) },
            selectedCategoryKey = selectedCategoryKey,
            onCategorySelected = onCategorySelected,
        )
        saveError?.let {
            Text(stringResource(it), color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
        }
        HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.chromeHairline)

        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
        ) {
            when {
                groups.isEmpty() ->
                    PackageEnvironmentEmptyState(
                        message = stringResource(R.string.pkg_no_env_vars),
                    )
                filteredGroups.isEmpty() ->
                    PackageEnvironmentEmptyState(
                        message = stringResource(R.string.pkg_env_empty_filter),
                    )
                else ->
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding =
                            androidx.compose.foundation.layout.PaddingValues(
                                start = 16.dp,
                                top = 10.dp,
                                end = 16.dp,
                                bottom = 14.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(
                            items = filteredGroups,
                            key = { group -> group.packageName },
                        ) { group ->
                            val isExpanded =
                                query.isNotBlank() || group.packageName in expandedPackageNames
                            PackageEnvironmentVariableGroupCard(
                                group = group,
                                values = editableValues,
                                expanded = isExpanded,
                                toggleEnabled = query.isBlank(),
                                editingEnabled = !isSaving,
                                onToggle = { onTogglePackage(group.packageName) },
                                onValueChange = onValueChange,
                            )
                        }
                    }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(mist.chromeFill.copy(alpha = 0.78f)),
        ) {
            HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.chromeHairline)
            FlowRow(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(
                    onClick = onOpenNetworkProxy,
                    enabled = !isSaving,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.VpnKey, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.pkg_env_network_proxy))
                }
                TextButton(
                    onClick = onCancel,
                    enabled = !isSaving,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(R.string.pkg_cancel))
                }
                Button(
                    onClick = onSave,
                    enabled = groups.isNotEmpty() && hasChanges && !isSaving,
                    shape = KiyoriUiShapes.pill,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(text = stringResource(if (isSaving) R.string.pkg_env_saving else R.string.pkg_save))
                }
            }
        }
    }
}

@Composable
private fun PackageEnvironmentVariablesHeader(
    packageCount: Int,
    variableCount: Int,
    missingRequiredVariableCount: Int,
    onClose: () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val closeChipColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.10f else 0.06f)
    val closeInteraction = remember { MutableInteractionSource() }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp)
                .padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KiyoriSemanticIconBadge(
            imageVector = Icons.Outlined.Settings,
            tone = KiyoriSemanticTone.CYAN,
            contentDescription = null,
            containerSize = 36.dp,
            iconSize = 19.dp,
            shape = KiyoriUiShapes.control,
        )
        Column(
            modifier = Modifier.weight(1f).padding(start = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(R.string.mcp_env_variables),
                modifier = Modifier.semantics { heading() },
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text =
                    stringResource(
                        R.string.pkg_env_summary,
                        packageCount,
                        variableCount,
                        missingRequiredVariableCount,
                    ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .size(48.dp)
                .kiyoriPressScale(closeInteraction)
                .clip(CircleShape)
                .clickable(
                    interactionSource = closeInteraction,
                    indication = null,
                    role = Role.Button,
                    onClickLabel = stringResource(R.string.close),
                    onClick = onClose,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .background(closeChipColor, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.close),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun PackageEnvironmentSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    KiyoriSearchField(
        value = value, onValueChange = onValueChange, modifier = modifier.fillMaxWidth(),
        placeholder = stringResource(R.string.pkg_env_search_hint),
        leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)) },
        trailingIcon = { if (value.isNotBlank()) IconButton(onClick = onClear) {
            Icon(Icons.Outlined.Close, stringResource(R.string.clear), Modifier.size(18.dp))
        } },
    )
}

@Composable
private fun PackageEnvironmentVariableGroupCard(
    group: PackageEnvironmentVariableGroup,
    values: Map<PackageEnvironmentVariableKey, String>,
    expanded: Boolean,
    toggleEnabled: Boolean,
    editingEnabled: Boolean,
    onToggle: () -> Unit,
    onValueChange: (PackageEnvironmentVariableKey, String) -> Unit,
) {
    val visual = resolvePackageCategoryVisual(group.categoryLabel)
    val colors = visual.resolveColors()
    val configuredCount =
        group.variables.count { variable -> values[variable.key].isNullOrBlank().not() }
    val missingRequiredCount =
        group.variables.count { variable ->
            variable.required && values[variable.key].isNullOrBlank()
        }
    val mist = kiyoriMistBackdropColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = KiyoriMotion.collapseEffectsSpec(reducedMotion),
        label = "PackageEnvironmentGroupChevron",
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.groupCard,
        color = mist.cardFill,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable(
                            enabled = toggleEnabled,
                            role = Role.Button,
                            onClick = onToggle,
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PackageCategoryIconBadge(
                    visual = visual,
                    contentDescription = null,
                    containerSize = 32.dp,
                    iconSize = 18.dp,
                    shape = KiyoriUiShapes.small,
                )
                Column(
                    modifier = Modifier.weight(1f).padding(start = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = group.displayName,
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        PackageEnvironmentStatusChip(
                            text = localizedPackageCategoryLabel(group.categoryLabel),
                            containerColor = colors.container,
                            contentColor = colors.icon,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (group.displayName != group.packageName) {
                            Text(
                                text = group.packageName,
                                modifier = Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text =
                                if (missingRequiredCount > 0) {
                                    stringResource(
                                        R.string.pkg_env_missing_required,
                                        missingRequiredCount,
                                    )
                                } else {
                                    stringResource(
                                        R.string.pkg_env_group_summary,
                                        group.variables.size,
                                        configuredCount,
                                    )
                                },
                            modifier =
                                if (group.displayName == group.packageName) {
                                    Modifier.weight(1f)
                                } else {
                                    Modifier
                                },
                            color =
                                if (missingRequiredCount > 0) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight =
                                if (missingRequiredCount > 0) {
                                    FontWeight.Medium
                                } else {
                                    FontWeight.Normal
                                },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Filled.ExpandMore,
                    contentDescription = null,
                    tint = colors.icon.copy(alpha = 0.82f),
                    modifier = Modifier.size(20.dp).rotate(chevronRotation),
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = KiyoriMotion.panelEnter(reducedMotion),
                exit = KiyoriMotion.panelExit(reducedMotion),
            ) {
                Column {
                    HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.rowDivider)
                    if (group.packageName == "com.kiyori.bilibili_toolkit") BilibiliEnvironmentAccountStatus()
                    val orderedVariables = group.variables.sortedBy { searchEnvironmentField(group.packageName, it.name)?.section ?: 0 }
                    val english = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language == "en"
                    orderedVariables.forEachIndexed { index, variable ->
                        val section = searchEnvironmentField(group.packageName, variable.name)?.section
                        val previousSection = orderedVariables.getOrNull(index - 1)?.let { searchEnvironmentField(group.packageName, it.name)?.section }
                        if (section != null && section != previousSection) {
                            Text(
                                text = if (english) listOf("Connection", "Search defaults", "Domains and location", "Timeouts and limits", "Advanced authentication")[section]
                                    else listOf("连接服务", "默认搜索参数", "域名与位置", "超时与限流", "高级认证")[section],
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp).semantics { heading() },
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        PackageEnvironmentVariableEditor(
                            variable = variable,
                            value = values[variable.key].orEmpty(),
                            visual = visual,
                            enabled = editingEnabled,
                            onValueChange = { value -> onValueChange(variable.key, value) },
                        )
                        if (index < orderedVariables.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                thickness = KiyoriSurfaceTokens.outlineWidth,
                                color = mist.rowDivider,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BilibiliEnvironmentAccountStatus() {
    val context = LocalContext.current
    val accounts = remember(context) { BilibiliAccountRepository.getInstance(context) }
    val account by accounts.account.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var login by remember { mutableStateOf(false) }
    LaunchedEffect(accounts) {
        try { accounts.load() }
        catch (c: CancellationException) { throw c }
        catch (e: Exception) { error = accountErrorMessage(e) }
        finally { loaded = true }
    }
    Column(Modifier.fillMaxWidth().padding(12.dp)) {
        Text(error ?: when {
            !loaded -> "正在读取设置账号…"
            account == null -> "设置账号：未登录，公开检索可用"
            account?.valid != true -> "设置账号：登录已失效"
            else -> "设置账号：${account?.name}" + if (account?.vip == true) " · 大会员" else ""
        }, style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { login = true }, enabled = loaded) { Text(if (account == null) "登录设置账号" else "管理设置账号") }
    }
    if (login) BilibiliLoginDialog(accounts) { login = false; error = null }
}

@Composable
private fun PackageEnvironmentVariableEditor(
    variable: PackageEnvironmentVariableItem,
    value: String,
    visual: PackageCategoryVisual,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
) {
    val categoryColors = visual.resolveColors()
    val english = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language == "en"
    val searchField =
        searchEnvironmentField(variable.key.ownerPackageName, variable.name)
            ?: searchGlobalEnvironmentField(variable.name)
    val displayName = searchField?.let { if (english) it.en else it.zh } ?: variable.name
    val endpointPreview =
        remember(variable.key.ownerPackageName, variable.name, value) {
            previewNormalizedSearchEndpoint(variable.key.ownerPackageName, variable.name, value)
        }
    val multiKeyCount =
        remember(variable.name, value) {
            countConfiguredMultiKeys(variable.name, value)
        }
    val biliSource = variable.key.ownerPackageName == "com.kiyori.bilibili_toolkit" && variable.name == "BILIBILI_ACCOUNT_SOURCE"
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Text(
                text = if (biliSource) "哔哩哔哩账号来源" else displayName,
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (variable.required) {
                PackageEnvironmentStatusChip(
                    text = stringResource(R.string.pkg_env_required),
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                )
            } else {
                PackageEnvironmentStatusChip(
                    text = stringResource(R.string.pkg_env_optional),
                    containerColor = categoryColors.container,
                    contentColor = categoryColors.icon,
                )
            }
        }
        if (variable.description.isNotBlank() || (variable.defaultValue != null && !variable.sensitive && variable.inputType != EnvVarInputType.PASSWORD)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (variable.description.isNotBlank()) {
                    Text(
                        text = variable.description,
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                variable.defaultValue?.takeUnless { variable.sensitive || variable.inputType == EnvVarInputType.PASSWORD }?.let { defaultValue ->
                    Text(
                        text = stringResource(R.string.pkg_default, defaultValue),
                        modifier =
                            if (variable.description.isNotBlank()) {
                                Modifier.weight(0.42f, fill = false)
                            } else {
                                Modifier.weight(1f)
                            },
                        color = categoryColors.icon,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        PackageEnvironmentValueField(
            value = if (biliSource) value.ifBlank { "settings" } else value,
            onValueChange = onValueChange,
            placeholder =
                stringResource(
                    if (variable.required) {
                        R.string.pkg_input_required
                    } else {
                        R.string.pkg_input_optional
                    },
            ),
            accentColor = categoryColors.icon,
            inputType = if (variable.sensitive) EnvVarInputType.PASSWORD else variable.inputType,
            allowedValues = variable.allowedValues,
            enabled = enabled,
            label = variable.name,
            multiline = variable.inputType == EnvVarInputType.JSON || variable.name == "OPENAI_WEB_SEARCH_ADDITIONAL_INSTRUCTIONS",
            choiceLabel = if (biliSource) { choice -> when (choice) { "settings" -> "设置账号（默认）"; "cookie" -> "独立 Cookie"; "guest" -> "游客"; else -> choice } } else { choice -> choice },
        )
        endpointPreview?.let { preview ->
            when (preview) {
                is SearchEndpointPreview.Valid -> {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = KiyoriUiShapes.small,
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    ) {
                        Text(
                            text =
                                if (english) {
                                    "Resolved endpoint: ${preview.normalizedUrl}"
                                } else {
                                    "自动适配地址：${preview.normalizedUrl}"
                                },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                is SearchEndpointPreview.Invalid -> {
                    Text(
                        text = preview.message,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        if (multiKeyCount != null && multiKeyCount > 0) {
            Text(
                text =
                    if (english) {
                        "$multiKeyCount unique key(s) detected · automatic round-robin rotation"
                    } else {
                        "已识别 $multiKeyCount 个去重密钥 · 请求自动轮询"
                    },
                style = MaterialTheme.typography.labelSmall,
                color = categoryColors.icon,
            )
        }
    }
}

/** 变量输入框与枚举选项的统一最小触控高度，避免两种输入形态在同一行高上互相错位。 */
private val PACKAGE_ENV_FIELD_MIN_HEIGHT = 48.dp

@Composable
private fun PackageEnvironmentValueField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    accentColor: androidx.compose.ui.graphics.Color,
    inputType: EnvVarInputType,
    allowedValues: List<String>,
    enabled: Boolean,
    label: String,
    multiline: Boolean = false,
    choiceLabel: (String) -> String = { it },
) {
    val choices =
        when (inputType) {
            EnvVarInputType.ENUM -> allowedValues
            EnvVarInputType.BOOLEAN -> listOf("true", "false")
            else -> emptyList()
        }
    if (choices.isNotEmpty()) {
        PackageEnvironmentChoiceField(
            value = value,
            choices = choices,
            onValueChange = onValueChange,
            accentColor = accentColor,
            enabled = enabled,
            choiceLabel = choiceLabel,
        )
        return
    }

    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    var passwordVisible by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) passwordVisible = false
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            passwordVisible = false
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    val isPassword = inputType == EnvVarInputType.PASSWORD
    val mist = kiyoriMistBackdropColors()
    Surface(
        // 一屏内可能有几十个变量，56 dp 的默认输入框行高会把说明和下一条变量挤出视野；
        // 收窄到与抽屉内搜索框一致的紧凑高度，文字与光标仍垂直居中。
        modifier = Modifier.fillMaxWidth().heightIn(min = PACKAGE_ENV_FIELD_MIN_HEIGHT),
        shape = KiyoriUiShapes.control,
        color = mist.sunkenFill,
        border =
            BorderStroke(
                width = if (focused) 1.5.dp else KiyoriSurfaceTokens.outlineWidth,
                color =
                    if (focused) {
                        accentColor
                    } else {
                        mist.cardHairline
                    },
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f).semantics { contentDescription = label },
                singleLine = !multiline,
                minLines = if (multiline) 2 else 1,
                maxLines = if (multiline) 6 else 1,
                readOnly = !enabled,
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType =
                            when (inputType) {
                                EnvVarInputType.NUMBER -> KeyboardType.Decimal
                                EnvVarInputType.PASSWORD -> KeyboardType.Password
                                else -> KeyboardType.Text
                            },
                    ),
                visualTransformation =
                    if (isPassword && !passwordVisible) {
                        PasswordVisualTransformation()
                    } else {
                        VisualTransformation.None
                    },
                textStyle =
                    MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                cursorBrush = SolidColor(accentColor),
                interactionSource = interactionSource,
                decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isBlank()) {
                            Text(
                                text = placeholder,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    }
                },
            )
            if (isPassword) {
                IconButton(
                    onClick = { passwordVisible = !passwordVisible },
                    modifier = Modifier.size(PACKAGE_ENV_FIELD_MIN_HEIGHT),
                ) {
                    Icon(
                        imageVector =
                            if (passwordVisible) {
                                Icons.Outlined.VisibilityOff
                            } else {
                                Icons.Outlined.Visibility
                            },
                        contentDescription =
                            stringResource(
                                if (passwordVisible) {
                                    R.string.pkg_env_hide_sensitive
                                } else {
                                    R.string.pkg_env_show_sensitive
                                },
                            ),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PackageEnvironmentChoiceField(
    value: String,
    choices: List<String>,
    onValueChange: (String) -> Unit,
    accentColor: androidx.compose.ui.graphics.Color,
    enabled: Boolean,
    choiceLabel: (String) -> String = { it },
) {
    val mist = kiyoriMistBackdropColors()
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        choices.forEach { choice ->
            val selected = value == choice
            Surface(
                modifier =
                    Modifier.heightIn(min = PACKAGE_ENV_FIELD_MIN_HEIGHT).selectable(
                        selected = selected,
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = { onValueChange(choice) },
                    ),
                shape = KiyoriUiShapes.pill,
                color =
                    if (selected) {
                        accentColor.copy(alpha = 0.14f)
                    } else {
                        mist.sunkenFill
                    },
                border =
                    BorderStroke(
                        width = if (selected) 1.5.dp else KiyoriSurfaceTokens.outlineWidth,
                        color =
                            if (selected) {
                                accentColor
                            } else {
                                mist.cardHairline
                            },
                    ),
            ) {
                // Surface 的最小高度不会替 Text 居中；容器负责对齐，并允许大字体自然增高。
                Box(
                    Modifier.heightIn(min = PACKAGE_ENV_FIELD_MIN_HEIGHT)
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = choiceLabel(choice),
                        color = if (selected) accentColor else MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                    )
                }
            }
        }
        IconButton(
            onClick = { onValueChange("") },
            enabled = enabled && value.isNotBlank(),
            modifier = Modifier.size(PACKAGE_ENV_FIELD_MIN_HEIGHT),
        ) {
            Icon(
                Icons.Outlined.Close,
                contentDescription = stringResource(R.string.pkg_env_clear_value),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun PackageEnvironmentStatusChip(
    text: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
) {
    Surface(
        modifier = Modifier.widthIn(max = 116.dp),
        shape = KiyoriUiShapes.pill,
        color = containerColor,
    ) {
        Text(
            text = text,
            color = contentColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            maxLines = 1,
        )
    }
}

@Composable
private fun PackageEnvironmentEmptyState(message: String) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        KiyoriStateMessage(
            title = message,
            badge = {
                KiyoriSemanticIconBadge(
                    imageVector = Icons.Filled.Check,
                    tone = KiyoriSemanticTone.CYAN,
                    contentDescription = null,
                    containerSize = 46.dp,
                    iconSize = 24.dp,
                    shape = CircleShape,
                )
            },
        )
    }
}
