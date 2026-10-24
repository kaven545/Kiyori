package com.kiyori.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.ai.assistance.operit.R

/**
 * 紧凑工具表单复用 Material 描边、标签、焦点、错误和密码语义。
 * 以最小高度代替固定高度，标签与大字体可自然增高；正文不裁切、不缩放密度。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KiyoriCompactTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    shape: Shape = KiyoriUiShapes.field,
    colors: TextFieldColors = OutlinedTextFieldDefaults.colors(),
    interactionSource: MutableInteractionSource? = null,
) {
    val interactions = interactionSource ?: remember { MutableInteractionSource() }
    val foreground = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    val invalidInput = stringResource(R.string.toolbox_invalid_input)
    // 调用方的焦点、测试和下拉菜单锚点必须附着到真正的编辑节点。
    BasicTextField(
        value = value, onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().heightIn(min = 44.dp)
            .semantics { if (isError) error(invalidInput) }
            .then(if (label != null) Modifier.padding(top = 7.dp) else Modifier),
        enabled = enabled, readOnly = readOnly,
        textStyle = textStyle.copy(color = textStyle.color.takeOrElse { foreground }),
        singleLine = singleLine, minLines = if (singleLine) 1 else minLines,
        maxLines = if (singleLine) 1 else maxLines,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        interactionSource = interactions,
        cursorBrush = SolidColor(if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary),
        decorationBox = { inner ->
            Column(Modifier.fillMaxWidth()) {
                // BasicTextField 只约束编辑节点；装饰布局仍可能按标签的固有宽度收缩。
                // 把最小宽度传入 DecorationBox，确保可见描边与实际编辑区域一致。
                Box(Modifier.fillMaxWidth(), propagateMinConstraints = true) {
                    OutlinedTextFieldDefaults.DecorationBox(
                        value = value, innerTextField = inner, enabled = enabled, singleLine = singleLine,
                        visualTransformation = visualTransformation, interactionSource = interactions,
                        isError = isError, label = label, placeholder = placeholder,
                        leadingIcon = leadingIcon, trailingIcon = trailingIcon,
                        colors = colors, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        container = {
                            OutlinedTextFieldDefaults.Container(
                                enabled = enabled, isError = isError, interactionSource = interactions,
                                colors = colors, shape = shape,
                            )
                        },
                    )
                }
                supportingText?.let { supporting ->
                    ProvideTextStyle(MaterialTheme.typography.bodySmall) {
                        CompositionLocalProvider(LocalContentColor provides if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) {
                            Box(Modifier.padding(start = 12.dp, top = 4.dp, end = 12.dp)) { supporting() }
                        }
                    }
                }
            }
        },
    )
}
