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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriUiShapes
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
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    leadingWidth: androidx.compose.ui.unit.Dp? = 30.dp,
    trailingWidth: androidx.compose.ui.unit.Dp = 48.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 11.dp, vertical = 5.dp),
    leadingSpacing: androidx.compose.ui.unit.Dp = 8.dp,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    BasicTextField(
        value = value, onValueChange = onValueChange, modifier = modifier,
        enabled = enabled, singleLine = singleLine, maxLines = maxLines,
        textStyle = textStyle.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        interactionSource = interactionSource,
        decorationBox = { inner ->
            KiyoriSearchDecoration(value.isEmpty(), enabled, label, placeholder, leadingIcon, trailingIcon,
                inner, leadingWidth, trailingWidth, contentPadding, leadingSpacing, focused)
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
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    BasicTextField(
        value = value, onValueChange = onValueChange, modifier = modifier, singleLine = singleLine,
        textStyle = textStyle.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        interactionSource = interactionSource,
        decorationBox = { inner ->
            KiyoriSearchDecoration(value.text.isEmpty(), true, null, placeholder, leadingIcon, trailingIcon,
                inner, focused = focused)
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KiyoriSearchDecoration(
    empty: Boolean, enabled: Boolean, label: (@Composable () -> Unit)?,
    placeholder: (@Composable () -> Unit)?, leading: (@Composable () -> Unit)?,
    trailing: (@Composable () -> Unit)?, inner: @Composable () -> Unit,
    leadingWidth: androidx.compose.ui.unit.Dp? = 30.dp,
    trailingWidth: androidx.compose.ui.unit.Dp = 48.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 11.dp, vertical = 5.dp),
    leadingSpacing: androidx.compose.ui.unit.Dp = 8.dp,
    focused: Boolean = false,
) {
    val layoutDirection = LocalLayoutDirection.current
    val reducedMotion = rememberKiyoriReducedMotion()
    val activeFocus = enabled && focused
    val borderWidth by animateDpAsState(
        targetValue = if (activeFocus) 2.dp else 1.dp,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "searchBorderWidth",
    )
    val borderColor by animateColorAsState(
        targetValue = if (activeFocus) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "searchBorderColor",
    )
    val containerColor by animateColorAsState(
        targetValue = if (activeFocus) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainerLow,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "searchContainerColor",
    )
    Column(Modifier.alpha(if (enabled) 1f else 0.38f)) {
        // 同时提供标签和格式提示的高级搜索保留标签，避免输入后丢失字段含义。
        if (label != null && placeholder != null) {
            ProvideTextStyle(MaterialTheme.typography.labelSmall) {
                Box(Modifier.padding(bottom = 4.dp)) { label() }
            }
        }
        Surface(shape = KiyoriUiShapes.field, color = containerColor,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            border = BorderStroke(borderWidth, borderColor)) {
            Row(Modifier.heightIn(min = KiyoriSearchGeometry.fieldHeight.dp)
                .padding(start = contentPadding.calculateStartPadding(layoutDirection),
                    end = contentPadding.calculateEndPadding(layoutDirection)), verticalAlignment = Alignment.CenterVertically) {
                // 为操作分配真实槽位，避免依赖越界触控扩张侵入输入文字或相邻按钮。
                // 图标仍可紧凑绘制；显式传入的旧30dp槽位不能压缩Material最小操作区域。
                if (leading != null) {
                    // 文本选项按内容占宽，图标仍保留调用方的固定槽位。
                    Box((if (leadingWidth == null) Modifier.wrapContentWidth() else Modifier.width(leadingWidth.coerceAtLeast(48.dp)))
                        .heightIn(min = 48.dp), contentAlignment = Alignment.Center) { leading() }
                    Spacer(Modifier.width(leadingSpacing))
                }
                // 内边距只属于文字。图标已有48dp真实空间，不能再叠成58dp高的搜索框。
                Box(Modifier.weight(1f).padding(top = contentPadding.calculateTopPadding(),
                    bottom = contentPadding.calculateBottomPadding()), contentAlignment = Alignment.CenterStart) {
                    if (empty) ProvideTextStyle(MaterialTheme.typography.bodyMedium) { (placeholder ?: label)?.invoke() }
                    inner()
                }
                if (trailing != null) {
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.width(trailingWidth.coerceAtLeast(48.dp)).heightIn(min = 48.dp), contentAlignment = Alignment.Center) { trailing() }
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
