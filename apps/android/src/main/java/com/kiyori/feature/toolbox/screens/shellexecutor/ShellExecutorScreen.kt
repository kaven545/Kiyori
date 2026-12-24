package com.kiyori.feature.toolbox.screens.shellexecutor

import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriStateMessage

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.runtime.tools.system.AndroidShellExecutor
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.KiyoriFolderIcon
import com.kiyori.ui.components.KiyoriStatusBadge
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.kiyoriIconColor
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import java.text.SimpleDateFormat
import java.util.*

/** 命令执行记录数据类 */
data class CommandRecord(
    val command: String,
    val result: AndroidShellExecutor.CommandResult,
    val timestamp: Long = System.currentTimeMillis()
)

/** 预设命令分类 */
enum class CommandCategory(val stringResId: Int) {
    SYSTEM(R.string.shell_executor_category_system),
    FILE(R.string.shell_executor_category_file),
    NETWORK(R.string.shell_executor_category_network),
    HARDWARE(R.string.shell_executor_category_hardware),
    PACKAGE(R.string.shell_executor_category_package)
}

@Composable
fun CommandCategory.getDisplayName(): String {
    return stringResource(stringResId)
}

/** 预设命令数据类 */
data class PresetCommand(
    val name: String,
    val command: String,
    val description: String,
    val category: CommandCategory,
    val icon: ImageVector
)

/**
 * Shell命令执行器屏幕
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ShellExecutorScreen(navController: NavController? = null) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val isCurrentScreen = LocalIsCurrentScreen.current
    val state: ShellExecutorViewModel = viewModel { ShellExecutorViewModel(context.applicationContext) }
    val focusManager = LocalFocusManager.current
    
    // 创建命令管理器
    val commandManager = remember { ShellCommandManager(context) }
    
    var commandInput by state::commandInput
    val isExecuting = state.isExecuting
    val commandHistory = state.commandHistory
    val errorMessage = state.errorMessage
    var showPresets by rememberSaveable { mutableStateOf(false) }
    var showClearHistory by rememberSaveable { mutableStateOf(false) }
    var showSuggestions by remember { mutableStateOf(false) }
    val suggestionsList = remember(commandInput, commandHistory) {
        commandHistory.map { it.command }.filter { it.startsWith(commandInput, ignoreCase = true) }.take(5)
    }
    val presetCommands = remember(commandManager) { commandManager.getPresetCommands() }
    val feedback = rememberKiyoriSnackbarFeedback()
    val reducedMotion = rememberKiyoriReducedMotion()

    fun executeCommand(command: String) {
        if (isExecuting || command.isBlank()) return
        focusManager.clearFocus()
        showSuggestions = false
        state.executeCommand(command)
    }

    val mist = kiyoriMistBackdropColors()
    BoxWithConstraints(Modifier.fillMaxSize().kiyoriMistBackdrop(mist).imePadding()) {
    val headerMaxHeight = maxHeight * .55f
    val presetsMaxHeight = maxHeight * .28f
    Column(modifier = Modifier.fillMaxSize()) {
        // 顶部区域
        Surface(
            modifier = Modifier.fillMaxWidth().heightIn(max = headerMaxHeight)
                .verticalScroll(rememberScrollState()),
            tonalElevation = 0.dp,
            color = mist.chromeFill
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Text(
                    text = stringResource(R.string.tool_shell_executor),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold
                    )
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = stringResource(R.string.tool_shell_executor_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(14.dp))

                // 命令输入区域
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        KiyoriCompactTextField(
                            value = commandInput,
                            onValueChange = { commandInput = it; showSuggestions = it.isNotBlank() },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text(stringResource(R.string.shell_executor_input_hint)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Terminal,
                                    contentDescription = stringResource(R.string.shell_executor_command),
                                    tint = kiyoriIconColor(Icons.Outlined.Terminal)
                                )
                            },
                            trailingIcon = {
                                if (commandInput.isNotEmpty()) {
                                    IconButton(onClick = { commandInput = "" }) {
                                        Icon(
                                            Icons.Outlined.Clear,
                                            contentDescription = stringResource(R.string.shell_executor_clear)
                                        )
                                    }
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = { executeCommand(commandInput) }
                            ),
                            singleLine = true,
                            shape = KiyoriUiShapes.field,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline
                            )
                        )
                        
                        // 用标准弹出菜单锚定输入框；不再把建议绘制到后续工具栏下面。
                        DropdownMenu(
                            expanded = showSuggestions && commandInput.isNotEmpty() && suggestionsList.isNotEmpty(),
                            onDismissRequest = { showSuggestions = false },
                            properties = androidx.compose.ui.window.PopupProperties(focusable = false),
                        ) {
                            suggestionsList.forEach { suggestion ->
                                DropdownMenuItem(
                                    text = { Text(suggestion, style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                    leadingIcon = { Icon(Icons.Outlined.History, null, Modifier.size(18.dp)) },
                                    onClick = { commandInput = suggestion; showSuggestions = false },
                                )
                            }
                        }
                    }
                    
                    Spacer(modifier = Modifier.width(8.dp))
                    
                    // 执行按钮
                    FilledTonalButton(
                        onClick = { executeCommand(commandInput) },
                        enabled = commandInput.trim().isNotEmpty() && !isExecuting,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp)
                    ) {
                        if (isExecuting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Send,
                                contentDescription = stringResource(R.string.shell_executor_execute),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                // 工具栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 清除历史按钮
                    if (commandHistory.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                showClearHistory = true
                            },
                            enabled = !isExecuting,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteSweep,
                                contentDescription = stringResource(R.string.shell_executor_clear_history),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.shell_executor_clear_history))
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }

                    // 预设命令切换按钮
                    TextButton(
                        onClick = { showPresets = !showPresets },
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Text(if (showPresets) stringResource(R.string.shell_executor_hide_presets) else stringResource(R.string.shell_executor_show_presets))
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = if (showPresets) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // 状态指示器
                if (isExecuting) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.shell_executor_executing),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // 预设命令区域
        AnimatedVisibility(
            visible = showPresets,
            enter = KiyoriMotion.panelEnter(reducedMotion),
            exit = KiyoriMotion.panelExit(reducedMotion),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            ) {
                val presetsByCategory = remember(presetCommands) {
                    presetCommands.groupBy { it.category }
                }
                
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                        .heightIn(max = presetsMaxHeight.coerceAtMost(180.dp))
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = stringResource(R.string.shell_executor_common_commands),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // 按分类显示预设命令
                    presetsByCategory.forEach { (category, commands) ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = category.getDisplayName(),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                            
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                maxItemsInEachRow = 2
                            ) {
                                commands.forEach { presetCommand ->
                                    PresetCommandChip(
                                        presetCommand = presetCommand,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            commandInput = presetCommand.command
                                            showPresets = false
                                        }
                                    )
                                }
                            }
                            
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                }
            }
        }

        // 结果区域
        Box(modifier = Modifier.weight(1f)) {
            if (commandHistory.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    KiyoriStateMessage(
                        title = stringResource(R.string.shell_executor_input_command_hint),
                        description = stringResource(R.string.shell_executor_view_results),
                        icon = Icons.Outlined.Code,
                        action = {
                            TextButton(onClick = { showPresets = !showPresets }) {
                                Text(stringResource(R.string.shell_executor_view_presets))
                            }
                        },
                    )
                }
            } else {
                // 命令历史记录
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(items = commandHistory, key = { it.command }) { record ->
                        CommandResultCard(
                            record = record,
                            onReExecute = { executeCommand(record.command) },
                            onCopied = { feedback.show("已复制命令输出") },
                            canExecute = !isExecuting
                        )
                    }

                    // 底部空间
                    item { Spacer(modifier = Modifier.height(80.dp)) }
                }
            }
        }
    }
    SnackbarHost(
        hostState = feedback.hostState,
        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
    )
    }

    if (isCurrentScreen && showClearHistory) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.shell_executor_clear_history),
            message = stringResource(R.string.shell_executor_clear_history_confirm),
            confirmText = stringResource(R.string.shell_executor_confirm),
            destructive = true,
            confirmEnabled = !isExecuting,
            onConfirm = {
                state.clearHistory()
                showClearHistory = false
            },
            onDismiss = { showClearHistory = false },
        )
    }

    // 错误提示
    if (isCurrentScreen && errorMessage != null) {
        KiyoriAlertDialog(
            onDismissRequest = { state.clearError() },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.shell_executor_error_title))
                }
            },
            text = { Text(
                localizedResources.getString(R.string.shell_executor_execute_failed, errorMessage),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) },
            confirmButton = {
                TextButton(
                    onClick = { state.clearError() },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.primary
                    )
                ) { Text(stringResource(R.string.shell_executor_confirm)) }
            },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }
}

/** 预设命令芯片 */
@Composable
fun PresetCommandChip(presetCommand: PresetCommand, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier
            .heightIn(min = 48.dp)
            .kiyoriPressScale(interactionSource),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            KiyoriFolderIcon(
                imageVector = presetCommand.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(16.dp)
            )
            
            Spacer(modifier = Modifier.width(8.dp))
            
            Text(
                text = presetCommand.name,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 命令结果卡片 */
@Composable
fun CommandResultCard(
    record: CommandRecord,
    onReExecute: () -> Unit = {},
    onCopied: () -> Unit = {},
    canExecute: Boolean = true,
) {
    val dateFormatter = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()) }
    val formattedDate = remember(record) { dateFormatter.format(Date(record.timestamp)) }
    
    var expanded by rememberSaveable(record.command, record.timestamp) { mutableStateOf(false) }
    val reducedMotion = rememberKiyoriReducedMotion()
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "shellResultChevron",
    )
    
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(
            defaultElevation = 0.dp
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 命令和时间信息
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { stateDescription = if (expanded) "已展开" else "已折叠" }
                    .clickable(
                        onClickLabel = if (expanded) stringResource(R.string.shell_executor_collapse) else stringResource(R.string.shell_executor_expand),
                    ) { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Terminal,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
                
                Spacer(modifier = Modifier.width(12.dp))
                
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = record.command,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    
                    Text(
                        text = formattedDate,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                
                Spacer(modifier = Modifier.width(8.dp))
                
                KiyoriStatusBadge(
                    label = if (record.result.success) "成功" else "码 ${record.result.exitCode}",
                    containerColor = if (record.result.success) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
                    contentColor = if (record.result.success) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                )

                Spacer(modifier = Modifier.width(6.dp))

                Icon(
                    imageVector = Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer { rotationZ = chevronRotation },
                )
            }

            // 命令输出结果
            AnimatedVisibility(
                visible = expanded,
                enter = KiyoriMotion.panelEnter(reducedMotion),
                exit = KiyoriMotion.panelExit(reducedMotion),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    // 标准输出
                    Text(
                        text = stringResource(R.string.shell_executor_command),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    ShellOutputText(record.command)
                    Spacer(modifier = Modifier.height(8.dp))
                    if (record.result.stdout.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.shell_executor_stdout),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            shape = KiyoriUiShapes.small
                        ) {
                            ShellOutputText(record.result.stdout)
                        }
                    }

                    // 标准错误
                    if (record.result.stderr.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = stringResource(R.string.shell_executor_stderr),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                            shape = KiyoriUiShapes.small
                        ) {
                            ShellOutputText(record.result.stderr, MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }

                    // 退出代码
                    Spacer(modifier = Modifier.height(8.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.shell_executor_exit_code, record.result.exitCode.toString()),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (record.result.exitCode == 0)
                                MaterialTheme.colorScheme.onSurface
                            else
                                MaterialTheme.colorScheme.error
                        )

                        Spacer(modifier = Modifier.weight(1f))

                        // 复制完整输出：stdout 与 stderr 分段保留，便于粘贴到对话或问题反馈。
                        val context = LocalContext.current
                        val copyText = remember(record) { shellRecordClipboardText(record) }
                        TextButton(
                            onClick = {
                                context.copyPlainTextToClipboard("shell", copyText)
                                onCopied()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(android.R.string.copy), style = MaterialTheme.typography.labelSmall)
                        }

                        // 重新执行按钮
                        TextButton(
                            onClick = onReExecute,
                            enabled = canExecute,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = stringResource(R.string.shell_executor_re_execute),
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                stringResource(R.string.shell_executor_re_execute),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 剪贴板文本：命令、标准输出、标准错误与退出码，空段省略。 */
internal fun shellRecordClipboardText(record: CommandRecord): String = buildString {
    append("$ ").append(record.command)
    if (record.result.stdout.isNotEmpty()) append("\n").append(record.result.stdout.trimEnd())
    if (record.result.stderr.isNotEmpty()) append("\n[stderr]\n").append(record.result.stderr.trimEnd())
    append("\n[exit ").append(record.result.exitCode).append("]")
}

/** 长输出在有界区域内滚动，保留完整内容与文本选择，避免一张历史卡占满页面。 */
@Composable
private fun ShellOutputText(text: String, color: Color = LocalContentColor.current) {
    CompositionLocalProvider(LocalContentColor provides color) {
        com.kiyori.ui.components.ToolboxTextOutput(text, Modifier.padding(12.dp))
    }
}
