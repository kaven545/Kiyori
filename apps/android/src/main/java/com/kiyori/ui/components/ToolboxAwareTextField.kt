package com.kiyori.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.LocalCompactToolboxForms
import com.kiyori.design.theme.KiyoriUiShapes
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R

/** DSL 保留 TextFieldValue 的 selection / IME composing 和 echo guard，只替换工具表单装饰。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ToolboxAwareTextField(
    value: TextFieldValue, onValueChange: (TextFieldValue) -> Unit, modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null, placeholder: (@Composable () -> Unit)? = null,
    prefix: (@Composable () -> Unit)? = null, suffix: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null, trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null, singleLine: Boolean = false,
    minLines: Int = 1, maxLines: Int = Int.MAX_VALUE, enabled: Boolean = true, readOnly: Boolean = false, isError: Boolean = false,
    textStyle: TextStyle = TextStyle.Default, visualTransformation: VisualTransformation = VisualTransformation.None,
    shape: Shape = KiyoriUiShapes.field,
) {
    if (!LocalCompactToolboxForms.current) {
        OutlinedTextField(value, onValueChange, modifier = modifier, label = label, placeholder = placeholder,
            prefix = prefix, suffix = suffix, leadingIcon = leadingIcon, trailingIcon = trailingIcon,
            supportingText = supportingText, singleLine = singleLine, minLines = minLines, maxLines = maxLines,
            enabled = enabled, readOnly = readOnly, isError = isError,
            textStyle = MaterialTheme.typography.bodyMedium.merge(textStyle), visualTransformation = visualTransformation, shape = shape)
        return
    }
    val interactions = remember { MutableInteractionSource() }
    val invalid = stringResource(R.string.toolbox_invalid_input)
    val colors = OutlinedTextFieldDefaults.colors()
    BasicTextField(value, onValueChange,
        modifier = modifier.heightIn(min = 48.dp).semantics { if (isError) error(invalid) }
            .then(if (label != null) Modifier.padding(top = 7.dp) else Modifier),
        enabled = enabled, readOnly = readOnly, textStyle = MaterialTheme.typography.bodyMedium.merge(textStyle).copy(
            color = if (!enabled) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                else textStyle.color.takeOrElse { MaterialTheme.colorScheme.onSurface }),
        singleLine = singleLine, minLines = if (singleLine) 1 else minLines,
        maxLines = if (singleLine) 1 else maxLines, visualTransformation = visualTransformation,
        interactionSource = interactions, cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorationBox = { inner ->
            OutlinedTextFieldDefaults.DecorationBox(value.text, inner, enabled, singleLine, visualTransformation,
                interactions, isError = isError, label = label, placeholder = placeholder, prefix = prefix,
                suffix = suffix, leadingIcon = leadingIcon, trailingIcon = trailingIcon, supportingText = supportingText,
                colors = colors, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                container = { OutlinedTextFieldDefaults.Container(enabled = enabled, isError = isError, interactionSource = interactions, colors = colors, shape = shape) })
        })
}
