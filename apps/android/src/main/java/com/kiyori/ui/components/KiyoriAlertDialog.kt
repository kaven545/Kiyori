package com.kiyori.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.ui.common.copyPlainTextToClipboard

/**
 * 全应用唯一的 C 类警示/确认/输入弹窗骨架。参数与 Material3 `AlertDialog` 对齐，便于全仓 500+ 业务弹窗零破坏自动升级；
 * 形状固定为 [KiyoriUiShapes.dialog]（28dp），容器采用 L2 晨雾实润浮层 + 0.5dp 发丝描边 + 顶缘高光，
 * 自动避让键盘与安全区并响应降低透明度/减弱动效。按钮顺序统一：取消在左、确认在右。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KiyoriAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    containerColor: Color = Color.Unspecified,
    iconContentColor: Color = AlertDialogDefaults.iconContentColor,
    titleContentColor: Color = AlertDialogDefaults.titleContentColor,
    textContentColor: Color = AlertDialogDefaults.textContentColor,
    tonalElevation: Dp = 0.dp,
    properties: DialogProperties = DialogProperties(),
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    val effectiveContainer = containerColor.takeIf { it != Color.Unspecified }
    val dismissLatest by rememberUpdatedState(onDismissRequest)
    Dialog(
        onDismissRequest = { if (properties.dismissOnBackPress) dismissLatest() },
        properties = DialogProperties(
            dismissOnBackPress = properties.dismissOnBackPress,
            dismissOnClickOutside = false,
            securePolicy = properties.securePolicy,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        KiyoriDialogOwnsScrim(enableBlurBehind = true)
        val enterProgress = remember(reducedMotion) { Animatable(if (reducedMotion) 1f else 0f) }
        LaunchedEffect(reducedMotion) {
            if (!reducedMotion) {
                enterProgress.animateTo(1f, KiyoriMotion.standardEffectsSpec(reducedMotion = false))
            }
        }
        val scrimColor = kiyoriSurfaceColors().modalScrim
        val dismissOnOutsideLatest by rememberUpdatedState(properties.dismissOnClickOutside)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind { drawRect(scrimColor.copy(alpha = scrimColor.alpha * enterProgress.value)) },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.matchParentSize().pointerInput(Unit) {
                    detectTapGestures { if (dismissOnOutsideLatest) dismissLatest() }
                },
            )
            Column(
                modifier = modifier
                    .safeDrawingPadding()
                    .imePadding()
                    .padding(horizontal = 24.dp, vertical = 20.dp)
                    .widthIn(min = 280.dp, max = 400.dp)
                    .fillMaxWidth()
                    .graphicsLayer {
                        val progress = enterProgress.value
                        alpha = progress
                        val scale = 0.95f + 0.05f * progress
                        scaleX = scale
                        scaleY = scale
                    }
                    .kiyoriModalDialogSurface(
                        shape = KiyoriUiShapes.dialog,
                        containerColor = effectiveContainer,
                    )
                    .pointerInput(Unit) {}
                    .semantics {
                        if (properties.dismissOnBackPress) {
                            dismiss {
                                dismissLatest()
                                true
                            }
                        }
                    }
                    .padding(24.dp),
            ) {
                if (icon != null) {
                    Box(
                        modifier = Modifier
                            .padding(bottom = 12.dp)
                            .align(Alignment.CenterHorizontally),
                    ) {
                        CompositionLocalProvider(LocalContentColor provides iconContentColor, content = icon)
                    }
                }
                if (title != null) {
                    Box(
                        modifier = Modifier
                            .padding(bottom = 12.dp)
                            .align(if (icon != null) Alignment.CenterHorizontally else Alignment.Start)
                            .semantics { heading() },
                    ) {
                        CompositionLocalProvider(LocalContentColor provides titleContentColor) {
                            ProvideTextStyle(
                                MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                                title,
                            )
                        }
                    }
                }
                if (text != null) {
                    Box(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(bottom = 20.dp)
                            .fillMaxWidth(),
                    ) {
                        CompositionLocalProvider(LocalContentColor provides textContentColor) {
                            ProvideTextStyle(MaterialTheme.typography.bodyMedium, text)
                        }
                    }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                ) {
                    dismissButton?.invoke()
                    confirmButton()
                }
            }
        }
    }
}

/** 弹窗确认按钮：统一 14dp 圆角胶囊层级；危险操作使用语义错误容器色；忙碌时内嵌进度并禁用。 */
@Composable
fun KiyoriDialogConfirmButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    destructive: Boolean = false,
    busy: Boolean = false,
) {
    val content: @Composable () -> Unit = {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = LocalContentColor.current,
            )
            Box(Modifier.size(8.dp))
        }
        Text(text, fontWeight = FontWeight.Medium)
    }
    if (destructive) {
        FilledTonalButton(
            onClick = onClick,
            enabled = enabled && !busy,
            shape = KiyoriUiShapes.control,
            modifier = Modifier.heightIn(min = 44.dp),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.error,
            ),
        ) { content() }
    } else {
        Button(
            onClick = onClick,
            enabled = enabled && !busy,
            shape = KiyoriUiShapes.control,
            modifier = Modifier.heightIn(min = 44.dp),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
        ) { content() }
    }
}

/** 弹窗取消按钮；统一柔和文字层级，通用任务弹窗忙碌时禁用。 */
@Composable
fun KiyoriDialogDismissButton(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        shape = KiyoriUiShapes.control,
        modifier = Modifier.heightIn(min = 44.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    ) { Text(text) }
}

/**
 * 普通/危险确认。[message] 应写清后果；[destructive] 只改变确认按钮语义色，不改变按钮顺序。
 * [busy] 时禁用确认、取消与外部关闭，避免任务进行中被误关闭后再次提交。
 */
@Composable
fun KiyoriConfirmDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmText: String = stringResource(R.string.confirm),
    dismissText: String = stringResource(R.string.cancel),
    destructive: Boolean = false,
    busy: Boolean = false,
    confirmEnabled: Boolean = true,
    icon: (@Composable () -> Unit)? = null,
    extraContent: (@Composable () -> Unit)? = null,
) {
    KiyoriAlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        icon = icon,
        iconContentColor =
            if (destructive) MaterialTheme.colorScheme.error else AlertDialogDefaults.iconContentColor,
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodyMedium)
                extraContent?.invoke()
            }
        },
        confirmButton = {
            KiyoriDialogConfirmButton(confirmText, onConfirm, enabled = confirmEnabled, destructive = destructive, busy = busy)
        },
        dismissButton = { KiyoriDialogDismissButton(dismissText, onDismiss, enabled = !busy) },
        properties = DialogProperties(dismissOnBackPress = !busy, dismissOnClickOutside = !busy),
    )
}

/**
 * 单行/多行文本输入。[validate] 返回错误文案时禁用确认并在字段下方提示；返回 null 表示可提交。
 * 首次打开自动聚焦并选中全部初始文本，单行模式回车即提交。
 */
@Composable
fun KiyoriTextInputDialog(
    title: String,
    initialValue: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    label: String? = null,
    placeholder: String? = null,
    message: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    confirmText: String = stringResource(R.string.confirm),
    dismissText: String = stringResource(R.string.cancel),
    busy: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    validate: (String) -> String? = { null },
) {
    // 输入是用户草稿；旋转或 Activity 重建后必须恢复文本及选区，不能重新套用初始值。
    var field by rememberSaveable(initialValue, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initialValue, selection = TextRange(0, initialValue.length)))
    }
    val error = validate(field.text)
    val canSubmit = error == null && !busy
    val focusRequester = remember { FocusRequester() }
    KiyoriAlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = {
            // 正文作为整体滚动：短屏/大字体时，独立的说明滚动区仍会把后面的输入框挤出可视区。
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                message?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
                KiyoriOutlinedTextField(
                    value = field,
                    onValueChange = { field = it },
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    enabled = !busy,
                    label = label?.let { { Text(it) } },
                    placeholder = placeholder?.let { { Text(it) } },
                    isError = error != null && field.text.isNotEmpty(),
                    supportingText = error?.takeIf { field.text.isNotEmpty() }?.let { { Text(it) } },
                    singleLine = singleLine,
                    minLines = if (singleLine) 1 else minLines,
                    maxLines = if (singleLine) 1 else maxOf(minLines, 6),
                    keyboardOptions = keyboardOptions.copy(imeAction = if (singleLine) ImeAction.Done else keyboardOptions.imeAction),
                    keyboardActions = KeyboardActions(onDone = { if (canSubmit) onConfirm(field.text) }),
                )
            }
            // Dialog 有独立组合；在字段所属组合中请求焦点，不能抢在窗口挂载前调用或吞掉失败。
            LaunchedEffect(focusRequester) { focusRequester.requestFocus() }
        },
        confirmButton = {
            KiyoriDialogConfirmButton(confirmText, { onConfirm(field.text) }, enabled = canSubmit, busy = busy)
        },
        dismissButton = { KiyoriDialogDismissButton(dismissText, onDismiss, enabled = !busy) },
        properties = DialogProperties(dismissOnBackPress = !busy, dismissOnClickOutside = !busy),
    )
}

/** 单选列表：整行可点、48dp 命中区；选择即生效并关闭，调用方持有选中值。 */
@Composable
fun <T> KiyoriChoiceDialog(
    title: String,
    options: List<T>,
    selected: T?,
    optionLabel: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    optionDescription: (@Composable (T) -> String?)? = null,
    dismissText: String = stringResource(R.string.cancel),
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                options.forEach { option ->
                    val isSelected = option == selected
                    val rowBg by animateColorAsState(
                        targetValue =
                            if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                            else Color.Transparent,
                        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                        label = "choiceRowBg",
                    )
                    Surface(
                        color = rowBg,
                        shape = KiyoriUiShapes.control,
                    ) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .clip(KiyoriUiShapes.control)
                                .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(option) })
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(selected = isSelected, onClick = null)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    optionLabel(option),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color =
                                        if (isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface,
                                )
                                optionDescription?.invoke(option)?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { KiyoriDialogDismissButton(dismissText, onDismiss) },
    )
}

/**
 * 信息/错误详情：正文可选择、可滚动，提供复制。[monospace] 用于堆栈和日志等需要保持对齐的内容。
 */
@Composable
fun KiyoriDetailDialog(
    title: String,
    detail: String,
    onDismiss: () -> Unit,
    monospace: Boolean = false,
    copyLabel: String = "Kiyori",
    properties: DialogProperties = DialogProperties(),
) {
    val context = LocalContext.current
    var copied by rememberSaveable(detail) { mutableStateOf(false) }
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = {
            if (monospace) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Box(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()).padding(12.dp)) {
                        SelectionContainer {
                            Text(
                                detail,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            } else {
                Box(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    SelectionContainer {
                        Text(
                            detail,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        },
        dismissButton = {
            KiyoriDialogDismissButton(
                stringResource(if (copied) R.string.kiyori_dialog_copied else android.R.string.copy),
                onClick = {
                    context.copyPlainTextToClipboard(copyLabel, detail)
                    copied = true
                },
            )
        },
        confirmButton = { KiyoriDialogConfirmButton(stringResource(R.string.confirm), onDismiss) },
        properties = properties,
    )
}
