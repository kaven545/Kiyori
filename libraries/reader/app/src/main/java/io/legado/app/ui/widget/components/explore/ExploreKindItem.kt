package io.legado.app.ui.widget.components.explore

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.Surface
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.legado.app.data.entities.rule.ExploreKind
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.card.GlassCard
import io.legado.app.ui.widget.components.text.AppText

@Composable
fun ExploreKindItem(
    kind: ExploreKind,
    isClickable: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isMiuix: Boolean,
    backgroundColor: androidx.compose.ui.graphics.Color = LegadoTheme.colorScheme.surfaceContainer,
    displayText: String = kind.title,
    isSelected: Boolean = false,
    trailingIcon: (@Composable () -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    textAlign: TextAlign = TextAlign.Center,
    minHeight: Dp = 0.dp,
    compact: Boolean = false,
) {
    CompositionLocalProvider(
        LocalMinimumInteractiveComponentSize provides Dp.Unspecified
    ) {

        val cornerRadius = 12.dp
        val containerColor = if (isSelected) {
            LegadoTheme.colorScheme.primaryContainer
        } else {
            backgroundColor
        }
        val contentColor = if (isSelected) {
            LegadoTheme.colorScheme.onPrimaryContainer
        } else if (isClickable) {
            LegadoTheme.colorScheme.onSurface
        } else {
            LegadoTheme.colorScheme.primary
        }
        val itemModifier = if (isClickable) {
            modifier.semantics(mergeDescendants = true) {
                contentDescription = displayText
                role = Role.Button
                if (isSelected) {
                    selected = true
                }
            }
        } else {
            modifier
        }

        if (compact && isClickable) {
            // 48dp 命中区承载紧凑可视表面；不能让共用 Card 的最小高度把文字留在上缘。
            Box(itemModifier.fillMaxWidth().heightIn(min = 48.dp)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick),
                contentAlignment = Alignment.Center) {
                Surface(shape = RoundedCornerShape(cornerRadius), color = containerColor,
                    contentColor = contentColor) {
                    KindText(displayText, true, contentColor, trailingIcon, textAlign, 32.dp)
                }
            }
        } else if (isClickable) {
            GlassCard(
                onClick = onClick,
                onLongClick = onLongClick,
                cornerRadius = cornerRadius,
                containerColor = containerColor,
                contentColor = contentColor,
                modifier = itemModifier,
            ) {
                KindText(
                    text = displayText,
                    isClickable = true,
                    contentColor = contentColor,
                    trailingIcon = trailingIcon,
                    textAlign = textAlign,
                    minHeight = minHeight.coerceAtLeast(48.dp),
                )
            }
        } else {
            GlassCard(
                cornerRadius = cornerRadius,
                containerColor = containerColor,
                contentColor = contentColor,
                modifier = itemModifier,
            ) {
                KindText(
                    text = displayText,
                    isClickable = false,
                    contentColor = contentColor,
                    trailingIcon = trailingIcon,
                    minHeight = minHeight,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun KindText(
    text: String,
    isClickable: Boolean,
    contentColor: androidx.compose.ui.graphics.Color = LegadoTheme.colorScheme.onSurface,
    trailingIcon: (@Composable () -> Unit)? = null,
    textAlign: TextAlign = TextAlign.Center,
    minHeight: Dp = 0.dp,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        AppText(
            text = text,
            color = contentColor,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (trailingIcon == null) 8.dp else 28.dp),
            style = LegadoTheme.typography.labelMediumEmphasized,
            textAlign = textAlign,
            overflow = TextOverflow.Ellipsis,
            maxLines = 2
        )
        if (trailingIcon != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 8.dp)
            ) {
                trailingIcon()
            }
        }
    }
}
