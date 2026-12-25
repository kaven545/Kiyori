package com.kiyori.feature.extensions.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.ToolPackage
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.extensions.components.EmptyState
import com.kiyori.ui.components.KiyoriLazyListScrollHandle

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PackageTabContent(
    packages: Map<String, ToolPackage>,
    enabledPackageNames: List<String>,
    isLoading: Boolean,
    isSearchActive: Boolean,
    onPackageClick: (String) -> Unit,
    onTogglePackage: (String, Boolean) -> Unit,
    onPackageLongClick: (String) -> Unit = {},
    missingRequiredEnvPackages: Set<String> = emptySet(),
    onConfigureEnv: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val enabledPackageNameSet = remember(enabledPackageNames) { enabledPackageNames.toSet() }
    val listState = rememberLazyListState()

    Box(
        modifier = Modifier
            .fillMaxSize()
    ) {
        if (packages.isEmpty() && isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            val orderedPackages =
                remember(packages, enabledPackageNameSet, context) {
                    buildScriptPackageCatalog(
                        packages = packages,
                        enabledPackageNames = enabledPackageNameSet,
                        context = context,
                    )
                }
            val groupedPackages = remember(orderedPackages) {
                orderedPackages.groupBy(ScriptPackageCatalogEntry::categoryKey)
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp)
            ) {
                if (packages.isEmpty()) {
                    item(key = "empty_packages_state") {
                        EmptyState(
                            message =
                                localizedResources.getString(
                                    if (isSearchActive) {
                                        R.string.no_matching_packages_found
                                    } else {
                                        R.string.no_script_packages_available
                                    }
                                )
                        )
                    }
                }

                groupedPackages.forEach { (categoryKey, packagesInCategory) ->
                    val category = packagesInCategory.first().categoryLabel
                    val categoryVisual = resolvePackageCategoryVisual(category)
                    val enabledInCategory = packagesInCategory.count { it.packageName in enabledPackageNameSet }

                    item(key = "category_group_$categoryKey") {
                        ScriptCategoryGroupCard(
                            categoryKey = categoryKey,
                            category = category,
                            categoryVisual = categoryVisual,
                            entries = packagesInCategory,
                            enabledCount = enabledInCategory,
                            enabledPackageNames = enabledPackageNameSet,
                            missingRequiredEnvPackages = missingRequiredEnvPackages,
                            forceExpanded = isSearchActive,
                            onPackageClick = onPackageClick,
                            onPackageLongClick = onPackageLongClick,
                            onTogglePackage = onTogglePackage,
                            onConfigureEnv = onConfigureEnv,
                        )
                    }
                }
            }
            KiyoriLazyListScrollHandle(
                listState = listState,
                modifier = Modifier.fillMaxSize().padding(vertical = 8.dp),
            )
        }

        if (isLoading && packages.isNotEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
    }
}

@Composable
private fun ScriptCategoryGroupCard(
    categoryKey: String,
    category: String,
    categoryVisual: PackageCategoryVisual,
    entries: List<ScriptPackageCatalogEntry>,
    enabledCount: Int,
    enabledPackageNames: Set<String>,
    missingRequiredEnvPackages: Set<String>,
    forceExpanded: Boolean,
    onPackageClick: (String) -> Unit,
    onPackageLongClick: (String) -> Unit,
    onTogglePackage: (String, Boolean) -> Unit,
    onConfigureEnv: ((String) -> Unit)?,
) {
    val categoryColors = categoryVisual.resolveColors()
    val localizedCategoryName = localizedPackageCategoryLabel(category)
    val reducedMotion = rememberKiyoriReducedMotion()
    var userExpanded by rememberSaveable(categoryKey) { mutableStateOf(true) }
    val expanded = forceExpanded || userExpanded
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = KiyoriMotion.collapseEffectsSpec(reducedMotion),
        label = "scriptCategoryChevron",
    )
    val headerInteraction = remember { MutableInteractionSource() }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(KiyoriUiShapes.control)
                    .clickable(
                        interactionSource = headerInteraction,
                        indication = ripple(),
                        role = Role.Button,
                    ) { userExpanded = !expanded }
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            com.kiyori.ui.components.KiyoriFolderIcon(
                imageVector = categoryVisual.icon.toImageVector(),
                contentDescription = null,
                tint = categoryColors.icon,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = localizedCategoryName,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f).semantics { heading() },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Surface(
                shape = KiyoriUiShapes.pill,
                color = if (enabledCount > 0) categoryColors.container else MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Text(
                    text = "$enabledCount/${entries.size}",
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    style = com.kiyori.design.theme.KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                    fontWeight = FontWeight.Medium,
                    color = if (enabledCount > 0) categoryColors.icon else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.Outlined.ExpandMore,
                contentDescription = if (expanded) stringResource(R.string.collapse_verb) else stringResource(R.string.expand_verb),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp).rotate(chevronRotation),
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = KiyoriMotion.panelEnter(reducedMotion),
            exit = KiyoriMotion.panelExit(reducedMotion),
        ) {
            val mistColors = com.kiyori.design.theme.kiyoriMistBackdropColors()
            com.kiyori.ui.components.settings.KiyoriSettingsGroupCard(
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    entries.forEachIndexed { index, entry ->
                        ScriptPackageRow(
                            packageEntry = entry,
                            isImported = entry.packageName in enabledPackageNames,
                            hasMissingRequiredEnv = entry.packageName in missingRequiredEnvPackages,
                            categoryVisual = categoryVisual,
                            onPackageClick = { onPackageClick(entry.packageName) },
                            onPackageLongClick = { onPackageLongClick(entry.packageName) },
                            onToggleImport = { isChecked -> onTogglePackage(entry.packageName, isChecked) },
                            onConfigureEnv = onConfigureEnv?.let { callback -> { callback(entry.packageName) } },
                        )
                        if (index != entries.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 62.dp, end = 14.dp),
                                thickness = com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth,
                                color = mistColors.rowDivider
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ScriptPackageRow(
    packageEntry: ScriptPackageCatalogEntry,
    isImported: Boolean,
    hasMissingRequiredEnv: Boolean,
    categoryVisual: PackageCategoryVisual,
    onPackageClick: () -> Unit,
    onPackageLongClick: () -> Unit,
    onToggleImport: (Boolean) -> Unit,
    onConfigureEnv: (() -> Unit)?,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .combinedClickable(
                    onClick = onPackageClick,
                    onLongClick = onPackageLongClick,
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PackageCategoryIconBadge(
            visual = categoryVisual,
            contentDescription = null,
            containerSize = 38.dp,
            iconSize = 20.dp,
            shape = KiyoriUiShapes.control,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = packageEntry.displayName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (packageEntry.description.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = packageEntry.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val isV2Script = packageEntry.apiVersion.trim().startsWith("2.")
            if (packageEntry.toolCount > 0 || packageEntry.envCount > 0 || !packageEntry.isBuiltIn || isV2Script) {
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isV2Script) {
                        val v2Colors = KiyoriSemanticTone.GREEN.resolveColors()
                        ScriptMetaBadge(
                            text = "API ${packageEntry.apiVersion}",
                            containerColor = v2Colors.container,
                            contentColor = v2Colors.icon
                        )
                    }
                    if (packageEntry.toolCount > 0) {
                        ScriptMetaBadge(
                            text = stringResource(R.string.pkg_tool_count, packageEntry.toolCount),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (packageEntry.envCount > 0) {
                        val (envText, envColors) =
                            when {
                                hasMissingRequiredEnv ->
                                    stringResource(R.string.pkg_env_setup_needed) to KiyoriSemanticTone.ORANGE.resolveColors()
                                packageEntry.hasRequiredEnv ->
                                    stringResource(R.string.pkg_env_ready) to KiyoriSemanticTone.GREEN.resolveColors()
                                else ->
                                    stringResource(R.string.pkg_env_var_count, packageEntry.envCount) to KiyoriSemanticTone.CYAN.resolveColors()
                            }
                        ScriptMetaBadge(
                            text = envText,
                            containerColor = envColors.container,
                            contentColor = envColors.icon,
                            onClick = onConfigureEnv,
                        )
                    }
                    if (!packageEntry.isBuiltIn) {
                        ScriptMetaBadge(
                            text = stringResource(R.string.external),
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        com.kiyori.ui.components.KiyoriSwitch(
            checked = isImported,
            onCheckedChange = onToggleImport,
        )
    }
}

@Composable
private fun ScriptMetaBadge(
    text: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
    onClick: (() -> Unit)? = null,
) {
    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = KiyoriUiShapes.small,
            color = containerColor
        ) {
            Text(
                text = text,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    } else {
        Surface(
            shape = KiyoriUiShapes.small,
            color = containerColor
        ) {
            Text(
                text = text,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
