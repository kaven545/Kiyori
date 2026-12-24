package com.kiyori.feature.workflows.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ExecutionStatus
import com.ai.assistance.operit.data.model.Workflow
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.workflows.viewmodel.WorkflowViewModel
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import com.kiyori.ui.components.CustomScaffold
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkflowListScreen(
    onNavigateToDetail: (String) -> Unit,
    viewModel: WorkflowViewModel = viewModel()
) {
    val context = LocalContext.current
    val workflowColors = KiyoriSemanticTone.ORANGE.resolveColors()
    val snackbarHostState = remember { SnackbarHostState() }

    var showCreateDialog by remember { mutableStateOf(false) }
    var showTemplateDialog by remember { mutableStateOf(false) }
    var showDeleteSelectedDialog by remember { mutableStateOf(false) }
    var isFabMenuExpanded by remember { mutableStateOf(false) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedWorkflowIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(viewModel.workflows, isSelectionMode) {
        if (!isSelectionMode) return@LaunchedEffect
        val existingIds = viewModel.workflows.map { it.id }.toSet()
        selectedWorkflowIds = selectedWorkflowIds.intersect(existingIds)
        if (viewModel.workflows.isEmpty()) {
            isSelectionMode = false
        }
    }

    LaunchedEffect(Unit) {
        viewModel.loadToolPkgWorkflowTemplates()
    }

    val selectedCount = selectedWorkflowIds.size
    val listError = viewModel.workflowListError

    val mist = kiyoriMistBackdropColors()
    CustomScaffold(
        modifier = Modifier.kiyoriMistBackdrop(mist),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                AnimatedVisibility(
                    visible = isFabMenuExpanded,
                    enter = fadeIn() + expandVertically(expandFrom = Alignment.Bottom),
                    exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Bottom)
                ) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (isSelectionMode) {
                            if (selectedCount > 0) {
                                SpeedDialAction(
                                    text = stringResource(R.string.workflow_delete_selected_with_count, selectedCount),
                                    icon = Icons.Outlined.Delete,
                                    onClick = {
                                        showDeleteSelectedDialog = true
                                        isFabMenuExpanded = false
                                    },
                                    tone = KiyoriSemanticTone.RED,
                                )
                            }
                            SpeedDialAction(
                                text = stringResource(R.string.exit_multi_select),
                                icon = Icons.Default.CheckCircle,
                                onClick = {
                                    selectedWorkflowIds = emptySet()
                                    isSelectionMode = false
                                    isFabMenuExpanded = false
                                },
                                tone = KiyoriSemanticTone.GREEN,
                            )
                        } else {
                            SpeedDialAction(
                                text = stringResource(R.string.workflow_create_blank),
                                icon = Icons.Outlined.Add,
                                onClick = {
                                    showCreateDialog = true
                                    isFabMenuExpanded = false
                                },
                                tone = KiyoriSemanticTone.ORANGE,
                            )
                            SpeedDialAction(
                                text = stringResource(R.string.workflow_create_from_template),
                                icon = Icons.Outlined.PlayCircle,
                                onClick = {
                                    showTemplateDialog = true
                                    isFabMenuExpanded = false
                                },
                                tone = KiyoriSemanticTone.PURPLE,
                            )
                            SpeedDialAction(
                                text = stringResource(R.string.multi_select),
                                icon = Icons.Default.CheckCircle,
                                onClick = {
                                    selectedWorkflowIds = emptySet()
                                    isSelectionMode = true
                                    isFabMenuExpanded = false
                                },
                                tone = KiyoriSemanticTone.BLUE,
                            )
                        }
                    }
                }

                FloatingActionButton(
                    onClick = { isFabMenuExpanded = !isFabMenuExpanded },
                    containerColor = workflowColors.container,
                    contentColor = workflowColors.icon,
                ) {
                    val rotation by animateFloatAsState(
                        targetValue = if (isFabMenuExpanded) 45f else 0f,
                        label = "fab_icon_rotation"
                    )
                    Icon(
                        Icons.Outlined.Add,
                        contentDescription = stringResource(R.string.workflow_create),
                        modifier = Modifier.rotate(rotation)
                    )
                }
            }
        }
    ) { paddingValues ->
        Box(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
            when {
                viewModel.isLoading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
                viewModel.workflows.isEmpty() -> {
                    val statusModifier = Modifier.align(Alignment.Center).verticalScroll(rememberScrollState())
                    if (listError != null) {
                        WorkflowListError(listError, onRetry = { viewModel.loadWorkflows() }, modifier = statusModifier)
                    } else {
                        KiyoriStateMessage(
                            title = stringResource(R.string.workflow_start_creation),
                            description = stringResource(R.string.workflow_automation_desc),
                            modifier = statusModifier,
                            badge = {
                                KiyoriSemanticIconBadge(
                                    imageVector = Icons.Outlined.PlayCircle,
                                    tone = KiyoriSemanticTone.ORANGE,
                                    contentDescription = null,
                                )
                            },
                            action = {
                                FilledTonalButton(
                                    onClick = { showCreateDialog = true },
                                    shape = KiyoriUiShapes.control,
                                ) { Text(stringResource(R.string.workflow_new)) }
                            },
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 92.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (listError != null) {
                            item(key = "workflow-list-read-error") {
                                WorkflowListError(listError, onRetry = { viewModel.loadWorkflows() })
                            }
                        }
                        if (isSelectionMode) {
                            item {
                                WorkflowSelectionBar(
                                    selectedCount = selectedCount,
                                    totalCount = viewModel.workflows.size,
                                    onSelectAll = {
                                        selectedWorkflowIds = viewModel.workflows.map { it.id }.toSet()
                                    },
                                    onClearSelection = {
                                        selectedWorkflowIds = emptySet()
                                    }
                                )
                            }
                        }

                        // 工作流列表
                        items(
                            items = viewModel.workflows,
                            key = { it.id }
                        ) { workflow ->
                            val isSelected = selectedWorkflowIds.contains(workflow.id)
                            WorkflowCard(
                                workflow = workflow,
                                onClick = {
                                    if (isSelectionMode) {
                                        selectedWorkflowIds = if (isSelected) {
                                            selectedWorkflowIds - workflow.id
                                        } else {
                                            selectedWorkflowIds + workflow.id
                                        }
                                    } else {
                                        onNavigateToDetail(workflow.id)
                                    }
                                },
                                onEnabledChange = { enabled ->
                                    viewModel.setWorkflowEnabled(workflow.id, enabled)
                                },
                                isSelectionMode = isSelectionMode,
                                isSelected = isSelected,
                                onSelectionChange = { selected ->
                                    selectedWorkflowIds = if (selected) {
                                        selectedWorkflowIds + workflow.id
                                    } else {
                                        selectedWorkflowIds - workflow.id
                                    }
                                }
                            )
                        }
                    }
                }
            }

            // 错误提示
            LaunchedEffect(viewModel.error) {
                val error = viewModel.error ?: return@LaunchedEffect
                snackbarHostState.showSnackbar(error)
                viewModel.clearError()
            }

            // 创建工作流对话框
            if (showCreateDialog) {
                CreateWorkflowDialog(
                    onDismiss = { showCreateDialog = false },
                    onCreate = { name, description ->
                        viewModel.createWorkflow(name, description) { workflow ->
                            showCreateDialog = false
                            onNavigateToDetail(workflow.id)
                        }
                    }
                )
            }

            if (showTemplateDialog) {
                TemplateTypeDialog(
                    onDismiss = { showTemplateDialog = false },
                    toolPkgTemplates = viewModel.toolPkgWorkflowTemplates,
                    onSelectIntentChatBroadcastTemplate = {
                        showTemplateDialog = false
                        viewModel.createIntentChatBroadcastTemplateWorkflow(context) { workflow ->
                            onNavigateToDetail(workflow.id)
                        }
                    },
                    onSelectChatTemplate = {
                        showTemplateDialog = false
                        viewModel.createChatTemplateWorkflow(context) { workflow ->
                            onNavigateToDetail(workflow.id)
                        }
                    },
                    onSelectConditionTemplate = {
                        showTemplateDialog = false
                        viewModel.createConditionTemplateWorkflow(context) { workflow ->
                            onNavigateToDetail(workflow.id)
                        }
                    },
                    onSelectLogicAndTemplate = {
                        showTemplateDialog = false
                        viewModel.createLogicAndTemplateWorkflow(context) { workflow ->
                            onNavigateToDetail(workflow.id)
                        }
                    },
                    onSelectLogicOrTemplate = {
                        showTemplateDialog = false
                        viewModel.createLogicOrTemplateWorkflow(context) { workflow ->
                            onNavigateToDetail(workflow.id)
                        }
                    },
                    onSelectExtractTemplate = {
                        showTemplateDialog = false
                        viewModel.createExtractTemplateWorkflow(context) { workflow ->
                            onNavigateToDetail(workflow.id)
                        }
                    },
                    onSelectErrorBranchTemplate = {
                        showTemplateDialog = false
                        viewModel.createErrorBranchTemplateWorkflow(context) { workflow ->
                            onNavigateToDetail(workflow.id)
                        }
                    },
                    onSelectSpeechTriggerTemplate = {
                        showTemplateDialog = false
                        viewModel.createSpeechTriggerTemplateWorkflow(context) { workflow ->
                            onNavigateToDetail(workflow.id)
                        }
                    },
                    onSelectToolPkgTemplate = { template ->
                        showTemplateDialog = false
                        viewModel.importToolPkgWorkflowTemplate(
                            containerPackageName = template.containerPackageName,
                            templateId = template.templateId
                        ) { workflow ->
                            onNavigateToDetail(workflow.id)
                        }
                    }
                )
            }

            if (showDeleteSelectedDialog) {
                KiyoriAlertDialog(
                    onDismissRequest = { showDeleteSelectedDialog = false },
                    title = { Text(stringResource(R.string.workflow_confirm_delete_title)) },
                    text = {
                        Text(
                            stringResource(
                                R.string.workflow_confirm_delete_selected_workflows_message,
                                selectedCount
                            )
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                val idsToDelete = selectedWorkflowIds.toList()
                                showDeleteSelectedDialog = false
                                isFabMenuExpanded = false
                                viewModel.deleteWorkflows(idsToDelete) {
                                    selectedWorkflowIds = emptySet()
                                    isSelectionMode = false
                                }
                            },
                            enabled = selectedCount > 0, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) {
                            Text(stringResource(R.string.workflow_delete))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showDeleteSelectedDialog = false }) {
                            Text(stringResource(R.string.workflow_close))
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun WorkflowListError(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val title = stringResource(R.string.workflow_load_failed)
    KiyoriStateMessage(
        title = title,
        description = message.takeUnless { it == title }.orEmpty(),
        modifier = modifier,
        action = {
            FilledTonalButton(onClick = onRetry, shape = KiyoriUiShapes.control) {
                Text(stringResource(R.string.toolbox_retry))
            }
        },
    )
}

@Composable
private fun WorkflowSelectionBar(
    selectedCount: Int,
    totalCount: Int,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit
) {
    val colors = KiyoriSemanticTone.ORANGE.resolveColors()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = colors.container,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, colors.icon.copy(alpha = 0.28f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.workflow_selected_count, selectedCount),
                style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelLarge),
                modifier = Modifier.weight(1f)
            )
            if (selectedCount < totalCount) {
                TextButton(onClick = onSelectAll, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.select_all_current_list))
                }
            }
            if (selectedCount > 0) {
                TextButton(onClick = onClearSelection, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.clear_selection))
                }
            }
        }
    }
}

@Composable
private fun TemplateTypeDialog(
    onDismiss: () -> Unit,
    toolPkgTemplates: List<PackageManager.ToolPkgWorkflowTemplate>,
    onSelectIntentChatBroadcastTemplate: () -> Unit,
    onSelectChatTemplate: () -> Unit,
    onSelectConditionTemplate: () -> Unit,
    onSelectLogicAndTemplate: () -> Unit,
    onSelectLogicOrTemplate: () -> Unit,
    onSelectExtractTemplate: () -> Unit,
    onSelectErrorBranchTemplate: () -> Unit,
    onSelectSpeechTriggerTemplate: () -> Unit,
    onSelectToolPkgTemplate: (PackageManager.ToolPkgWorkflowTemplate) -> Unit
) {
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            KiyoriSemanticIconBadge(
                imageVector = Icons.Outlined.PlayCircle,
                tone = KiyoriSemanticTone.ORANGE,
                contentDescription = null,
            )
        },
        title = { Text(stringResource(R.string.workflow_select_template_type)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TemplateTypeItem(
                    title = stringResource(R.string.workflow_template_intent_chat_broadcast_title),
                    subtitle = stringResource(R.string.workflow_template_intent_chat_broadcast_desc),
                    onClick = onSelectIntentChatBroadcastTemplate
                )
                TemplateTypeItem(
                    title = stringResource(R.string.workflow_template_chat_title),
                    subtitle = stringResource(R.string.workflow_template_chat_desc),
                    onClick = onSelectChatTemplate
                )
                TemplateTypeItem(
                    title = stringResource(R.string.workflow_template_condition_title),
                    subtitle = stringResource(R.string.workflow_template_condition_desc),
                    onClick = onSelectConditionTemplate
                )
                TemplateTypeItem(
                    title = stringResource(R.string.workflow_template_logic_and_title),
                    subtitle = stringResource(R.string.workflow_template_logic_and_desc),
                    onClick = onSelectLogicAndTemplate
                )
                TemplateTypeItem(
                    title = stringResource(R.string.workflow_template_logic_or_title),
                    subtitle = stringResource(R.string.workflow_template_logic_or_desc),
                    onClick = onSelectLogicOrTemplate
                )
                TemplateTypeItem(
                    title = stringResource(R.string.workflow_template_extract_title),
                    subtitle = stringResource(R.string.workflow_template_extract_desc),
                    onClick = onSelectExtractTemplate
                )
                TemplateTypeItem(
                    title = stringResource(R.string.workflow_template_error_branch_title),
                    subtitle = stringResource(R.string.workflow_template_error_branch_desc),
                    onClick = onSelectErrorBranchTemplate
                )
                TemplateTypeItem(
                    title = stringResource(R.string.workflow_template_speech_trigger_title),
                    subtitle = stringResource(R.string.workflow_template_speech_trigger_desc),
                    onClick = onSelectSpeechTriggerTemplate
                )
                if (toolPkgTemplates.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.workflow_template_toolpkg_section),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    toolPkgTemplates.forEach { template ->
                        val subtitle =
                            buildString {
                                append(template.containerPackageName)
                                if (template.description.isNotBlank()) {
                                    append(" · ")
                                    append(template.description)
                                }
                            }
                        TemplateTypeItem(
                            title = template.displayName,
                            subtitle = subtitle,
                            onClick = { onSelectToolPkgTemplate(template) }
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.workflow_close))
            }
        }
    )
}

@Composable
private fun TemplateTypeItem(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = CardDefaults.outlinedCardBorder()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = Icons.Outlined.PlayCircle,
                tone = KiyoriSemanticTone.ORANGE,
                contentDescription = null,
                containerSize = 34.dp,
                iconSize = 18.dp,
                shape = KiyoriUiShapes.control,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SpeedDialAction(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    tone: KiyoriSemanticTone,
) {
    val colors = tone.resolveColors()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Card(
            shape = MaterialTheme.shapes.small,
            colors = CardDefaults.cardColors(containerColor = kiyoriSurfaceColors().popup),
            elevation = CardDefaults.cardElevation(defaultElevation = KiyoriSurfaceTokens.popupElevation)
        ) {
            Text(
                text = text,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelLarge
            )
        }
        SmallFloatingActionButton(
            onClick = onClick,
            containerColor = colors.container,
            contentColor = colors.icon
        ) {
            Icon(icon, contentDescription = text)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkflowCard(
    workflow: Workflow,
    onClick: () -> Unit,
    onEnabledChange: (Boolean) -> Unit = {},
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onSelectionChange: (Boolean) -> Unit = {}
) {
    val mist = kiyoriMistBackdropColors()
    val workflowColors = KiyoriSemanticTone.ORANGE.resolveColors()
    val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = Modifier
            .fillMaxWidth()
            .kiyoriPressScale(interactionSource, enabled = true),
        shape = KiyoriUiShapes.groupCard,
        color = if (isSelected) workflowColors.container else mist.cardFill,
        border = BorderStroke(
            KiyoriSurfaceTokens.outlineWidth,
            if (isSelected) workflowColors.icon.copy(alpha = 0.36f) else mist.cardHairline,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            // 标题行
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = Icons.Outlined.PlayCircle,
                    tone = KiyoriSemanticTone.ORANGE,
                    contentDescription = null,
                    containerSize = 34.dp,
                    iconSize = 18.dp,
                    shape = KiyoriUiShapes.control,
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = workflow.name,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Medium
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Row(
                    modifier = Modifier.padding(start = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!workflow.enabled) {
                        Box(
                            modifier = Modifier
                                .clip(MaterialTheme.shapes.extraSmall)
                                .background(MaterialTheme.colorScheme.errorContainer)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.workflow_disabled),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }

                    if (isSelectionMode) {
                        Checkbox(
                            checked = isSelected,
                            onCheckedChange = { onSelectionChange(it) }
                        )
                    } else {
                        Switch(
                            checked = workflow.enabled,
                            onCheckedChange = onEnabledChange,
                            colors =
                                SwitchDefaults.colors(
                                    checkedThumbColor = workflowColors.icon,
                                    checkedTrackColor = workflowColors.container,
                                ),
                        )
                    }
                }
            }
            
            // 描述
            if (workflow.description.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = workflow.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 18.sp
                )
            }
            
            Spacer(modifier = Modifier.height(12.dp))
            
            // 执行状态信息
            workflow.lastExecutionStatus?.let { status ->
                ExecutionStatusBar(
                    status = status,
                    lastExecutionTime = workflow.lastExecutionTime,
                    totalExecutions = workflow.totalExecutions,
                    successRate = if (workflow.totalExecutions > 0) {
                        (workflow.successfulExecutions.toFloat() / workflow.totalExecutions * 100).toInt()
                    } else 0
                )
                Spacer(modifier = Modifier.height(12.dp))
            }
            
            // 底部信息栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 节点数量
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "${workflow.nodes.size}",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = workflowColors.icon
                        )
                        Text(
                            text = stringResource(R.string.workflow_node),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        )
                    }
                    
                    // 执行次数
                    if (workflow.totalExecutions > 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Outlined.PlayCircle,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            )
                            Text(
                                text = "${workflow.totalExecutions}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            )
                        }
                    }
                }
                
                // 更新时间
                Text(
                    text = formatDate(workflow.updatedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                )
            }
        }
    }
}

@Composable
fun ExecutionStatusBar(
    status: ExecutionStatus,
    lastExecutionTime: Long?,
    totalExecutions: Int,
    successRate: Int
) {
    val successColors = KiyoriSemanticTone.GREEN.resolveColors()
    val failedColors = KiyoriSemanticTone.RED.resolveColors()
    val runningColors = KiyoriSemanticTone.BLUE.resolveColors()
    val warningColors = KiyoriSemanticTone.ORANGE.resolveColors()
    val (statusColor, statusIcon, statusText) = when (status) {
        ExecutionStatus.SUCCESS -> Triple(
            successColors.icon,
            Icons.Filled.CheckCircle,
            stringResource(R.string.workflow_execution_success)
        )
        ExecutionStatus.FAILED -> Triple(
            failedColors.icon,
            Icons.Filled.Error,
            stringResource(R.string.workflow_execution_failed)
        )
        ExecutionStatus.RUNNING -> Triple(
            runningColors.icon,
            Icons.Outlined.PlayCircle,
            stringResource(R.string.workflow_execution_running)
        )
    }
    
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(statusColor.copy(alpha = 0.08f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                statusIcon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = statusColor
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Medium
                    ),
                    color = statusColor
                )
                lastExecutionTime?.let {
                    Text(
                        text = formatRelativeTime(it),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    )
                }
            }
        }
        
        if (totalExecutions > 0 && status != ExecutionStatus.RUNNING) {
            Text(
                text = "$successRate%",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold
                ),
                color = if (successRate >= 80) {
                    successColors.icon
                } else if (successRate >= 50) {
                    warningColors.icon
                } else {
                    failedColors.icon
                }
            )
        }
    }
}

@Composable
fun CreateWorkflowDialog(
    onDismiss: () -> Unit,
    onCreate: (String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            KiyoriSemanticIconBadge(
                imageVector = Icons.Outlined.Add,
                tone = KiyoriSemanticTone.ORANGE,
                contentDescription = null,
            )
        },
        title = { Text(stringResource(R.string.workflow_create)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                KiyoriOutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.workflow_name)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                
                KiyoriOutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.workflow_description)) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 5
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(name, description) },
                enabled = name.isNotBlank()
            ) {
                Text(stringResource(R.string.workflow_action_create))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.workflow_close))
            }
        }
    )
}

private fun formatDate(timestamp: Long): String {
    val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    return sdf.format(Date(timestamp))
}

@Composable
private fun formatRelativeTime(timestamp: Long): String {
    val now = System.currentTimeMillis()
    val diff = now - timestamp

    return when {
        diff < 60_000 -> stringResource(R.string.time_just_now)
        diff < 3600_000 -> stringResource(R.string.time_minutes_ago, diff / 60_000)
        diff < 86400_000 -> stringResource(R.string.time_hours_ago, diff / 3600_000)
        diff < 604800_000 -> stringResource(R.string.time_days_ago, diff / 86400_000)
        else -> formatDate(timestamp)
    }
}

