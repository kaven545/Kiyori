package com.kiyori.feature.settings.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.kiyori.app.ai.shell.kiyoriSettingsOutlinedTextFieldColors
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.permissions.PermissionLevel
import com.kiyori.feature.permissions.ToolPermissionSystem
import com.kiyori.feature.settings.components.KiyoriSettingsSectionCard
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolPermissionSettingsScreen(navigateBack: () -> Unit) {
    val context = LocalContext.current
    val settingsColors = LocalKiyoriSettingsColors.current
    val toolHandler = remember { AIToolHandler.getInstance(context) }
    val toolPermissionSystem = remember { ToolPermissionSystem.getInstance(context) }
    val scope = rememberCoroutineScope()

    val allTools = remember {
        toolHandler
            .getAllToolNames()
            .filterNot { it == "package_proxy" || it == "proxy" || it == "search" }
            .sortedWith(compareBy<String> { it.lowercase(Locale.ROOT) }.thenBy { it })
    }
    val toolPermissions = remember { mutableStateMapOf<String, PermissionLevel>() }
    val masterSwitch = toolPermissionSystem.masterSwitchFlow.collectAsState(initial = PermissionLevel.ASK).value
    var masterSwitchInput by remember { mutableStateOf(masterSwitch) }

    LaunchedEffect(allTools) {
        allTools.forEach { toolName ->
            val override = toolPermissionSystem.getToolPermissionOverride(toolName)
            if (override != null) {
                toolPermissions[toolName] = override
            }
        }
    }

    LaunchedEffect(masterSwitch) {
        masterSwitchInput = masterSwitch
    }

    fun handlePermissionChange(toolName: String, newLevel: PermissionLevel) {
        val currentLevel = toolPermissions[toolName]
        if (currentLevel == newLevel) {
            // 再次点击已显式设置的级别即清除覆盖，后端会回落到全局默认策略（ASK 与内置默认放行规则仍生效）。
            toolPermissions.remove(toolName)
            scope.launch {
                toolPermissionSystem.clearToolPermission(toolName)
            }
        } else {
            // Otherwise, move it to the new level
            toolPermissions[toolName] = newLevel
            scope.launch {
                toolPermissionSystem.saveToolPermission(toolName, newLevel)
            }
        }
    }

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.kiyori_ai_settings_tool_permissions),
        onBack = navigateBack,
    ) { paddingValues ->
        val toolsByLevel = groupToolPermissionsByLevel(toolPermissions)
        LazyColumn(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
        item {
            val allowCount = toolsByLevel[PermissionLevel.ALLOW].orEmpty().size
            val askCount = toolsByLevel[PermissionLevel.ASK].orEmpty().size
            val forbidCount = toolsByLevel[PermissionLevel.FORBID].orEmpty().size
            KiyoriSettingsSectionCard(
                title = stringResource(R.string.global_permission_switch),
                subtitle = stringResource(R.string.global_permission_switch_description),
                icon = Icons.Default.Security,
                iconTone = KiyoriSemanticTone.RED,
                footerNote = stringResource(R.string.tool_permission_instruction_content),
                trailingHeader = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val green = KiyoriSemanticTone.GREEN.resolveColors()
                        val blue = KiyoriSemanticTone.BLUE.resolveColors()
                        val red = KiyoriSemanticTone.RED.resolveColors()
                        Surface(shape = KiyoriUiShapes.pill, color = green.container) {
                            Text(
                                text = "+$allowCount",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = green.icon
                            )
                        }
                        Surface(shape = KiyoriUiShapes.pill, color = blue.container) {
                            Text(
                                text = "~$askCount",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = blue.icon
                            )
                        }
                        Surface(shape = KiyoriUiShapes.pill, color = red.container) {
                            Text(
                                text = "-$forbidCount",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = red.icon
                            )
                        }
                    }
                }
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    CompactPermissionLevelSelector(
                        selectedLevel = masterSwitchInput,
                        onLevelSelected = { level ->
                            masterSwitchInput = level
                            scope.launch {
                                toolPermissionSystem.saveMasterSwitch(level)
                            }
                        }
                    )
                }
            }
        }

        item {
            PermissionGroup(
                level = PermissionLevel.ALLOW,
                allTools = allTools,
                toolsInLevel = toolsByLevel[PermissionLevel.ALLOW].orEmpty(),
                toolHandler = toolHandler,
                onToolToggled = { toolName -> handlePermissionChange(toolName, PermissionLevel.ALLOW) }
            )
        }
        item {
            PermissionGroup(
                level = PermissionLevel.ASK,
                allTools = allTools,
                toolsInLevel = toolsByLevel[PermissionLevel.ASK].orEmpty(),
                toolHandler = toolHandler,
                onToolToggled = { toolName -> handlePermissionChange(toolName, PermissionLevel.ASK) }
            )
        }
        item {
            PermissionGroup(
                level = PermissionLevel.FORBID,
                allTools = allTools,
                toolsInLevel = toolsByLevel[PermissionLevel.FORBID].orEmpty(),
                toolHandler = toolHandler,
                onToolToggled = { toolName -> handlePermissionChange(toolName, PermissionLevel.FORBID) }
            )
        }
        }
    }
}

internal fun groupToolPermissionsByLevel(
    overrides: Map<String, PermissionLevel>
): Map<PermissionLevel, Set<String>> =
    PermissionLevel.entries.associateWith { level ->
        overrides.filterValues { it == level }.keys
    }

@Composable
private fun PermissionGroup(
    level: PermissionLevel,
    allTools: List<String>,
    toolsInLevel: Set<String>,
    toolHandler: AIToolHandler,
    onToolToggled: (String) -> Unit
) {
    val settingsColors = LocalKiyoriSettingsColors.current
    var showToolSelector by remember { mutableStateOf(false) }

    val (title, description, color) = when (level) {
        PermissionLevel.ALLOW -> Triple(
            stringResource(R.string.permission_level_allow),
            stringResource(R.string.permission_level_allow_description),
            MaterialTheme.colorScheme.primary
        )
        PermissionLevel.FORBID -> Triple(
            stringResource(R.string.permission_level_forbid),
            stringResource(R.string.permission_level_forbid_description),
            MaterialTheme.colorScheme.error
        )
        PermissionLevel.ASK -> Triple(
            stringResource(R.string.permission_level_ask),
            stringResource(R.string.permission_level_ask_description),
            MaterialTheme.colorScheme.secondary
        )
    }

    Card(
        shape = KiyoriUiShapes.card,
        colors = CardDefaults.cardColors(containerColor = settingsColors.cardBackground),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .background(color, CircleShape)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { showToolSelector = true }) {
                    Icon(Icons.Outlined.Add, contentDescription = stringResource(R.string.add_tool), tint = color)
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (toolsInLevel.isNotEmpty()) {
                toolsInLevel
                    .sortedWith(compareBy<String> { it.lowercase(Locale.ROOT) }.thenBy { it })
                    .forEach { toolName ->
                        ToolChip(toolName = toolName, onRemove = { onToolToggled(toolName) })
                    }
            } else {
                Text(
                    stringResource(R.string.no_tools_in_group),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    if (showToolSelector) {
        ToolSelectorDialog(
            allTools = allTools,
            toolsInLevel = toolsInLevel,
            toolHandler = toolHandler,
            onDismiss = { showToolSelector = false },
            onToolToggled = onToolToggled
        )
    }
}

@Composable
private fun ToolChip(toolName: String, onRemove: () -> Unit) {
    Row(
        modifier = Modifier
            .padding(vertical = 4.dp)
            .clip(KiyoriUiShapes.small)
            .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            toolName,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSecondaryContainer
        )
        IconButton(onClick = onRemove, modifier = Modifier.size(40.dp)) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.remove_tool),
                modifier = Modifier
                    .size(18.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
private fun ToolSelectorDialog(
    allTools: List<String>,
    toolsInLevel: Set<String>,
    toolHandler: AIToolHandler,
    onDismiss: () -> Unit,
    onToolToggled: (String) -> Unit
) {
    val settingsColors = LocalKiyoriSettingsColors.current
    var searchQuery by remember { mutableStateOf("") }
    val descriptions = remember(allTools) {
        allTools.associateWith { toolHandler.getToolDescription(it) }
    }
    val filteredTools =
        remember(searchQuery, allTools, descriptions) {
            val normalizedQuery = searchQuery.trim()
            if (normalizedQuery.isEmpty()) {
                allTools
            } else {
                allTools.filter { toolName ->
                    val description = descriptions[toolName]
                    toolName.contains(normalizedQuery, ignoreCase = true) ||
                        (
                            description != null &&
                                description.contains(normalizedQuery, ignoreCase = true)
                        )
                }
            }
        }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Card(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth(0.92f)
                .heightIn(max = 560.dp)
                .imePadding(),
            shape = KiyoriUiShapes.dialog,
            colors = CardDefaults.cardColors(containerColor = kiyoriSurfaceColors().popup),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(modifier = Modifier.padding(vertical = 16.dp)) {
                Text(
                    stringResource(R.string.select_tools),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                KiyoriSearchField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text(stringResource(R.string.search_tools)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                )
                Spacer(modifier = Modifier.height(16.dp))
                LazyColumn(modifier = Modifier.weight(1f)) {
                    if (filteredTools.isEmpty()) {
                        item {
                            KiyoriStateMessage(
                                title = stringResource(R.string.tool_permission_search_empty),
                            )
                        }
                    } else {
                        items(filteredTools, key = { toolName -> toolName }) { toolName ->
                            val isSelected = toolsInLevel.contains(toolName)
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .toggleable(value = isSelected, role = Role.Checkbox, onValueChange = { onToolToggled(toolName) })
                                        .heightIn(min = 48.dp)
                                        .padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = null,
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = toolName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    val description = descriptions[toolName]
                                    if (!description.isNullOrBlank()) {
                                        Text(
                                            text = description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    KiyoriDialogConfirmButton(
                        text = stringResource(R.string.done),
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompactPermissionLevelSelector(
    selectedLevel: PermissionLevel,
    onLevelSelected: (PermissionLevel) -> Unit
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PermissionLevel.values().forEach { level ->
            val isSelected = selectedLevel == level
            val (containerColor, textColor) = when {
                isSelected -> Pair(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
                else -> Pair(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface)
            }

            Box(
                modifier = Modifier
                    .clip(KiyoriUiShapes.control)
                    .background(containerColor)
                    .border(1.dp, MaterialTheme.colorScheme.primary, KiyoriUiShapes.control)
                    .clickable { onLevelSelected(level) }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = when (level) {
                        PermissionLevel.ALLOW -> stringResource(R.string.permission_level_allow)
                        PermissionLevel.ASK -> stringResource(R.string.permission_level_ask)
                        PermissionLevel.FORBID -> stringResource(R.string.forbid)
                    },
                    color = textColor,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}
