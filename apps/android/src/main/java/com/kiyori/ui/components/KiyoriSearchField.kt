package com.kiyori.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriLayoutTokens
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion

/** 搜索框继承所属页面主题；保留48dp操作槽，大字自然增高，不重复叠加图标垂直内边距。 */
@Composable
internal fun KiyoriSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    label: String? = null,
    placeholder: String? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    flexibleLeading: Boolean = false,
    trailingWidth: Dp = KiyoriLayoutTokens.minimumTouchTarget,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    BasicTextField(
        value = value, onValueChange = onValueChange, modifier = modifier.searchName(label ?: placeholder),
        enabled = enabled, singleLine = singleLine, maxLines = maxLines,
        textStyle = textStyle.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        interactionSource = interactionSource,
        decorationBox = { inner ->
            KiyoriSearchDecoration(value.isEmpty(), enabled, label, placeholder, leadingIcon, trailingIcon,
                inner, textStyle, focused, flexibleLeading, trailingWidth)
        },
    )
}

/** TextFieldValue 保留市场顶栏的选择区与输入法 composing 状态。 */
@Composable
internal fun KiyoriSearchField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    placeholder: String? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    BasicTextField(
        value = value, onValueChange = onValueChange, modifier = modifier.searchName(placeholder), singleLine = singleLine,
        textStyle = textStyle.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        interactionSource = interactionSource,
        decorationBox = { inner ->
            KiyoriSearchDecoration(value.text.isEmpty(), true, null, placeholder, leadingIcon, trailingIcon,
                inner, textStyle, focused)
        },
    )
}

/** 输入后提示会消失，字段名仍需保留。调用方在前面声明的专用名称优先。 */
private fun Modifier.searchName(name: String?): Modifier =
    if (name.isNullOrBlank()) this else semantics { contentDescription = name }

/** 平台选择等文字入口只能使用操作与编辑区之外的余量，避免大字下输入光标被挤出。 */
private fun Modifier.searchSelectorWidth(trailing: Dp): Modifier = layout { measurable, constraints ->
    val available = constraints.maxWidth - (trailing + 8.dp + 80.dp).roundToPx()
    val limit = available.coerceAtLeast(KiyoriLayoutTokens.minimumTouchTarget.roundToPx())
    val selector = measurable.measure(constraints.copy(maxWidth = minOf(limit, constraints.maxWidth)))
    layout(selector.width, selector.height) { selector.placeRelative(0, 0) }
}

@Composable
private fun KiyoriSearchDecoration(
    empty: Boolean, enabled: Boolean, label: String?,
    placeholder: String?, leading: (@Composable () -> Unit)?,
    trailing: (@Composable () -> Unit)?, inner: @Composable () -> Unit,
    textStyle: TextStyle, focused: Boolean,
    flexibleLeading: Boolean = false,
    trailingWidth: Dp = KiyoriLayoutTokens.minimumTouchTarget,
) {
    val target = KiyoriLayoutTokens.minimumTouchTarget
    val endSlot = if (trailing == null) 0.dp else trailingWidth.coerceAtLeast(target)
    val reducedMotion = rememberKiyoriReducedMotion()
    val mistColors = kiyoriMistBackdropColors()
    val activeFocus = enabled && focused
    val borderWidth by animateDpAsState(
        targetValue = if (activeFocus) 1.5.dp else 0.75.dp,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "searchBorderWidth",
    )
    val borderColor by animateColorAsState(
        targetValue = if (activeFocus) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "searchBorderColor",
    )
    val containerColor by animateColorAsState(
        targetValue = if (activeFocus) MaterialTheme.colorScheme.surface else mistColors.sunkenFill,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "searchContainerColor",
    )
    Column(Modifier.alpha(if (enabled) 1f else 0.38f)) {
        // 同时提供标签和格式提示的高级搜索保留标签，避免输入后丢失字段含义。
        if (label != null && placeholder != null) {
            Text(label, Modifier.padding(bottom = 4.dp).clearAndSetSemantics {},
                style = MaterialTheme.typography.labelMedium,
                color = if (activeFocus) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Surface(shape = KiyoriUiShapes.pill, color = containerColor,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            border = BorderStroke(borderWidth, borderColor)) {
            Row(Modifier.heightIn(min = KiyoriSearchGeometry.fieldHeight.dp)
                .padding(
                    start = if (leading == null) KiyoriLayoutTokens.pagePadding else if (flexibleLeading) 12.dp else 4.dp,
                    end = if (trailing == null) KiyoriLayoutTokens.pagePadding else 4.dp,
                ), verticalAlignment = Alignment.CenterVertically) {
                // 48dp 槽内已有图标留白，不再叠加一轮文字边距。
                if (leading != null) {
                    val slot = if (flexibleLeading) Modifier.searchSelectorWidth(endSlot) else Modifier.width(target)
                    Box(slot.heightIn(min = target), contentAlignment = Alignment.Center,
                        propagateMinConstraints = flexibleLeading) { leading() }
                    if (flexibleLeading) Spacer(Modifier.width(8.dp))
                }
                Box(Modifier.weight(1f).padding(vertical = 4.dp), contentAlignment = Alignment.CenterStart) {
                    val hint = placeholder ?: label
                    if (empty && hint != null) {
                        // 单行提示不应在首个字符输入时突然收缩。高级检索的格式示例保留完整换行。
                        val example = label != null && placeholder != null
                        Text(hint, if (example) Modifier else Modifier.clearAndSetSemantics {},
                            style = textStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (example) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
                    }
                    inner()
                }
                if (trailing != null) {
                    // 把槽位约束传给按钮本身，不能只让父容器可见 48dp 而按钮仍只占内部图案区。
                    Box(Modifier.width(endSlot).heightIn(min = target), contentAlignment = Alignment.Center,
                        propagateMinConstraints = true) { trailing() }
                }
            }
        }
    }
}

/** 全屏搜索和静态搜索入口共用左右槽位，避免进入搜索后输入框跳位或变宽。 */
@Composable
internal fun KiyoriSearchTopBar(
    leading: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
        Row(modifier.fillMaxWidth().padding(horizontal = KiyoriSearchGeometry.horizontalPadding.dp,
            vertical = KiyoriSearchGeometry.verticalPadding.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KiyoriSearchGeometry.gap.dp)) {
            Box(Modifier.width(KiyoriSearchGeometry.leadingAction.dp).height(KiyoriSearchGeometry.trailingAction.dp),
                contentAlignment = Alignment.Center) { leading() }
            content()
            Box(Modifier.size(KiyoriSearchGeometry.trailingAction.dp), contentAlignment = Alignment.Center) { trailing() }
        }
    }
}
