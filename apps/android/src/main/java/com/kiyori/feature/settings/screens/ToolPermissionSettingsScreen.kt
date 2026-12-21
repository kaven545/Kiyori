package com.kiyori.feature.settings.screens

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import kotlinx.coroutines.CancellationException
import com.kiyori.feature.permissions.ToolPolicySnapshot
import kotlinx.coroutines.flow.collect
import com.kiyori.feature.settings.components.AssistantSearch
import com.kiyori.feature.settings.components.AssistantHeading
import com.kiyori.feature.settings.components.AssistantSections
import com.kiyori.feature.settings.components.AssistantNoMatches
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.permissions.PermissionLevel
import com.kiyori.feature.permissions.ToolPermissionSystem
import com.kiyori.feature.settings.components.KiyoriSettingsSectionCard
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolPermissionSettingsScreen(navigateBack: () -> Unit) {
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val toolHandler = remember { AIToolHandler.getInstance(context) }
    val toolPermissionSystem = remember { ToolPermissionSystem.getInstance(context) }
    val scope = rememberCoroutineScope()

    val allTools = remember {
        toolHandler
            .getAllToolNames()
            .filterNot { it == "package_proxy" || it == "proxy" || it == "search" }
            .sortedWith(compareBy<String> { it.lowercase(Locale.ROOT) }.thenBy { it })
    }
    val descriptions = remember(allTools) { allTools.associateWith { toolHandler.getToolDescription(it) } }
    var snapshot by remember { mutableStateOf<ToolPolicySnapshot?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var writing by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(allTools, attempt) {
        failed = false
        try {
            toolPermissionSystem.observePolicy(allTools).collect { snapshot = it }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            snapshot = null
            failed = true
        }
    }

    fun writeRule(action: suspend () -> Unit) {
        if (writing || snapshot == null) return
        writing = true
        scope.launch {
            try {
                action()
                editing = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                scope.launch { snackbar.showSnackbar(context.getString(R.string.save_failed)) }
            } finally {
                writing = false
            }
        }
    }

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.kiyori_ai_settings_tool_permissions),
        onBack = navigateBack,
        snackbarHostState = snackbar,
    ) { paddingValues ->
        val policy = snapshot
        if (policy == null) {
            Box(Modifier.fillMaxSize().padding(paddingValues), contentAlignment = Alignment.Center) {
                if (failed) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.assistant_ws_rules_error))
                        TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.toolbox_retry)) }
                    }
                } else {
                    CircularProgressIndicator()
                }
            }
            return@KiyoriSettingsWorkspacePage
        }
        val levels = PermissionLevel.entries
        val groups = remember(policy) { groupToolPermissionsByLevel(policy.overrides) }
        val visible = remember(query, filter, policy, allTools) {
            val term = query.trim()
            allTools.filter { name ->
                val matches = name.contains(term, ignoreCase = true) ||
                    descriptions[name]?.contains(term, ignoreCase = true) == true
                matches && when (filter) {
                    0 -> true
                    1 -> name in policy.overrides
                    else -> name in groups[levels[filter - 2]].orEmpty()
                }
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(paddingValues),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "global") {
                KiyoriSettingsSectionCard(
                    title = stringResource(R.string.assistant_ws_policy),
                    subtitle = stringResource(R.string.assistant_ws_policy_note),
                    icon = Icons.Default.Security,
                    iconTone = KiyoriSemanticTone.BLUE,
                ) {
                    Box(Modifier.padding(12.dp)) {
                        CompactPermissionLevelSelector(policy.master, !writing) { level ->
                            if (level != policy.master) writeRule { toolPermissionSystem.saveMasterSwitch(level) }
                        }
                    }
                }
            }
            item(key = "tools") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistantSearch(query, stringResource(R.string.assistant_ws_rule_search)) {
                        query = it
                        editing = null
                    }
                    AssistantSections(
                        titles = listOf(
                            stringResource(R.string.assistant_ws_all) + " · " + allTools.size,
                            stringResource(R.string.assistant_ws_exceptions) + " · " + policy.overrides.size,
                        ) + levels.map { level -> permissionLabel(level) + " · " + groups[level].orEmpty().size },
                        selected = filter,
                    ) { filter = it; editing = null }
                    if (writing) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            if (visible.isEmpty()) {
                item { AssistantNoMatches { query = ""; filter = 0 } }
            }
            items(visible, key = { "tool:$it" }) { name ->
                val explicit = policy.overrides[name]
                val effective = policy.effective.getValue(name)
                Surface(shape = KiyoriUiShapes.card, color = LocalKiyoriSettingsColors.current.cardBackground) {
                    Column(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().clickable(enabled = !writing) {
                                editing = if (editing == name) null else name
                            }.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            AssistantHeading(name, descriptions[name])
                            Text(
                                stringResource(
                                    if (explicit == null) R.string.assistant_ws_automatic else R.string.assistant_ws_explicit,
                                    permissionLabel(effective),
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (explicit == null) MaterialTheme.colorScheme.onSurfaceVariant
                                    else MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (editing == name) {
                            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                                CompactPermissionLevelSelector(explicit, !writing) { level ->
                                    writeRule { toolPermissionSystem.saveToolPermission(name, level) }
                                }
                                if (explicit != null) {
                                    TextButton(
                                        enabled = !writing,
                                        onClick = { writeRule { toolPermissionSystem.clearToolPermission(name) } },
                                    ) {
                                        Text(stringResource(R.string.assistant_ws_inherit))
                                    }
                                }
                            }
                        }
                    }
                }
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
private fun permissionLabel(level: PermissionLevel): String =
    stringResource(
        when (level) {
            PermissionLevel.ALLOW -> R.string.permission_level_allow
            PermissionLevel.ASK -> R.string.permission_level_ask
            PermissionLevel.FORBID -> R.string.permission_level_forbid
        }
    )

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompactPermissionLevelSelector(
    selectedLevel: PermissionLevel?,
    enabled: Boolean,
    onLevelSelected: (PermissionLevel) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PermissionLevel.entries.forEach { level ->
            val selected = selectedLevel == level
            Row(
                modifier = Modifier
                    .clip(KiyoriUiShapes.control)
                    .selectable(selected, enabled, Role.RadioButton) { onLevelSelected(level) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected, onClick = null, enabled = enabled)
                Spacer(Modifier.width(6.dp))
                Text(permissionLabel(level), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
