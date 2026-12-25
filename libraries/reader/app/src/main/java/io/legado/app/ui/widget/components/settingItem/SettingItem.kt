package io.legado.app.ui.widget.components.settingItem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.rememberReaderMistTokens
import io.legado.app.ui.widget.components.CompactPreferenceLayout
import io.legado.app.ui.widget.components.LocalSplicedColumnGroupState
import io.legado.app.ui.widget.components.card.SettingCard
import io.legado.app.ui.widget.components.menuItem.RoundDropdownMenu
import io.legado.app.ui.widget.components.text.AppText

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingItem(
    modifier: Modifier = Modifier,
    painter: Painter? = null,
    imageVector: ImageVector? = null,
    color: Color? = null,
    cornerRadius: androidx.compose.ui.unit.Dp = 4.dp,
    title: String,
    description: String? = null,
    option: String? = null,
    trailingContent: @Composable (() -> Unit)? = null,
    dropdownMenu: (@Composable (onDismiss: () -> Unit) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    semanticRole: Role? = null,
    semanticStateDescription: String? = null,
    semanticToggleState: Boolean? = null,
    expanded: Boolean = false,
    onExpandChange: ((Boolean) -> Unit)? = null,
    expandContent: (@Composable ColumnScope.() -> Unit)? = null
) {

    var showMenu by remember { mutableStateOf(false) }
    val isExpandable = expandContent != null && onExpandChange != null
    val hasAction = onClick != null || onLongClick != null || dropdownMenu != null || isExpandable
    // 嵌入晨雾分组内由 SplicedColumnGroup 统一绘制毛玻璃底与 20dp 边线，行内不再叠画第二层卡片底与 4dp 边框。
    val useFlatMistGroupRow = LocalSplicedColumnGroupState.current.insideGroup &&
        color == null &&
        rememberReaderMistTokens() != null

    SettingCard(
        modifier = modifier
            .fillMaxWidth(),
        cornerRadius = if (useFlatMistGroupRow) 0.dp else cornerRadius,
        colors = CardDefaults.cardColors(
            containerColor = when {
                color != null -> color
                useFlatMistGroupRow -> Color.Transparent
                else -> MaterialTheme.colorScheme.surfaceContainerLow
            }
        ),
    ) {
        Column {
            CompactPreferenceLayout(
                modifier = Modifier
                    .semantics(mergeDescendants = true) {
                        semanticRole?.let { role = it }
                        semanticStateDescription?.let { stateDescription = it }
                        semanticToggleState?.let {
                            toggleableState = if (it) ToggleableState.On else ToggleableState.Off
                        }
                        if (!enabled) disabled()
                    }
                    .then(if (hasAction) Modifier.combinedClickable(
                        enabled = enabled,
                        role = semanticRole,
                        onClick = {
                            when {
                                dropdownMenu != null -> showMenu = true
                                isExpandable -> onExpandChange.invoke(!expanded)
                                else -> onClick?.invoke()
                            }
                        },
                        onLongClick = if (dropdownMenu != null || onLongClick != null) {
                            {
                                if (dropdownMenu != null) showMenu = true
                                onLongClick?.invoke()
                            }
                        } else null
                    ) else Modifier),
                leadingContent = if (painter != null || imageVector != null) {
                    {
                        if (painter != null) {
                            Icon(
                                painter = painter,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else if (imageVector != null) {
                            val chrome = io.legado.app.embedded.LocalReaderDesign.current?.chrome
                            if (io.legado.app.embedded.LocalReaderSettingsIcons.current && chrome != null) {
                                chrome.SettingsIcon(imageVector)
                            } else {
                                Icon(
                                    imageVector = imageVector,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else null,
                supportingContent = if (description != null || option != null) {
                    {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            description?.let {
                                AppText(
                                    it,
                                    style = LegadoTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            option?.let {
                                AppText(
                                    it,
                                    style = LegadoTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                } else null,
                trailingContent = if (isExpandable || trailingContent != null || dropdownMenu != null) {
                    {
                        Box(contentAlignment = Alignment.Center) {
                            if ((isExpandable || dropdownMenu != null) && trailingContent == null) {
                                val rotation by animateFloatAsState(
                                    if (expanded || showMenu) 180f else 0f,
                                    label = "arrow"
                                )
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = null,
                                    modifier = Modifier.rotate(rotation)
                                )
                            } else {
                                trailingContent?.invoke()
                            }

                            dropdownMenu?.let { menu ->
                                RoundDropdownMenu(
                                    expanded = showMenu,
                                    onDismissRequest = { showMenu = false }) {
                                    menu { showMenu = false }
                                }
                            }
                        }
                    }
                } else null,
            ) {
                AppText(
                    text = title,
                    style = LegadoTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
                )
            }

            if (isExpandable) {
                AnimatedVisibility(
                    visible = expanded,
                    enter = expandVertically(expandFrom = Alignment.Top),
                    exit = shrinkVertically(shrinkTowards = Alignment.Top)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp, top = 8.dp)
                    ) {
                        expandContent.invoke(this)
                    }
                }
            }
        }
    }
}
