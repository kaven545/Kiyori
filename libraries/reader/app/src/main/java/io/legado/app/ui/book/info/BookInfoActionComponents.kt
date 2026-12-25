package io.legado.app.ui.book.info

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.outlined.Book
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.ReaderMistDimensions
import io.legado.app.ui.theme.rememberReaderMistTokens
import io.legado.app.ui.widget.components.card.GlassCard
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.text.AnimatedTextLine
import kotlinx.coroutines.delay

@Composable
internal fun BookInfoActions(
    inBookshelf: Boolean,
    hasShelfDuplicates: Boolean,
    onShelfClick: () -> Unit,
    onTocClick: () -> Unit,
    onGroupClick: () -> Unit,
    onSourceClick: () -> Unit,
    onReadRecordClick: () -> Unit,
) {
    val mistTokens = rememberReaderMistTokens()
    var awaitingShelfAddition by rememberSaveable { mutableStateOf(false) }
    var showShelfRemoveHint by rememberSaveable { mutableStateOf(false) }
    var showLongPressGroupHint by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(inBookshelf) {
        if (awaitingShelfAddition && inBookshelf) {
            awaitingShelfAddition = false
            showShelfRemoveHint = true
            delay(1000)
            showShelfRemoveHint = false
            showLongPressGroupHint = true
            delay(1000)
            showLongPressGroupHint = false
        } else if (!inBookshelf) {
            awaitingShelfAddition = false
            showShelfRemoveHint = false
            showLongPressGroupHint = false
        }
    }

    // 未入架但书架里已有同作品副本时，把书架按钮标成冲突态：点击会弹冲突 Sheet，
    // 提前告诉用户这一步要问「共存还是迁移」。
    // 已入架时按钮不高亮：可做的事情（副本 / 分组 / 删除）改由点击后的删除 Sheet 给出。
    val conflictHighlight = !inBookshelf && hasShelfDuplicates
    val shelfLabel = when {
        showShelfRemoveHint -> stringResource(R.string.click_to_remove)
        showLongPressGroupHint -> stringResource(R.string.long_press_group)
        inBookshelf -> stringResource(R.string.already_in_bookshelf)
        conflictHighlight -> stringResource(R.string.bookshelf_conflict_hint)
        else -> stringResource(R.string.add_to_bookshelf)
    }
    val shelfDescription = when {
        conflictHighlight -> stringResource(R.string.bookshelf_conflict_hint_desc)
        else -> shelfLabel
    }

    val rowBackground = if (mistTokens != null) Color.Transparent else LegadoTheme.colorScheme.surface

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBackground)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BookInfoActionCard(
            modifier = Modifier.weight(1f),
            icon = when {
                conflictHighlight -> Icons.Default.Shuffle
                inBookshelf -> Icons.Outlined.Book
                else -> Icons.Default.BookmarkAdd
            },
            label = shelfLabel,
            contentDescription = shelfDescription,
            containerColor = if (conflictHighlight) {
                LegadoTheme.colorScheme.secondaryContainer
            } else {
                LegadoTheme.colorScheme.surfaceContainerLow
            },
            contentColor = if (conflictHighlight) {
                LegadoTheme.colorScheme.onSecondaryContainer
            } else {
                LegadoTheme.colorScheme.onSurface
            },
            onLongClick = onGroupClick,
            onClick = {
                if (!inBookshelf) {
                    awaitingShelfAddition = true
                } else {
                    awaitingShelfAddition = false
                    showShelfRemoveHint = false
                    showLongPressGroupHint = false
                }
                onShelfClick()
            },
        )
        BookInfoActionCard(
            modifier = Modifier.weight(1f),
            icon = Icons.AutoMirrored.Outlined.FormatListBulleted,
            label = stringResource(R.string.view_toc),
            onClick = onTocClick
        )
        BookInfoActionCard(
            modifier = Modifier.weight(1f),
            icon = Icons.Default.Code,
            label = stringResource(R.string.change_origin),
            onClick = onSourceClick
        )
        BookInfoActionCard(
            modifier = Modifier.weight(1f),
            icon = Icons.Default.Timeline,
            label = stringResource(R.string.read_record),
            onClick = onReadRecordClick
        )
    }
}

@Composable
private fun BookInfoActionCard(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    label: String,
    contentDescription: String = label,
    containerColor: Color = LegadoTheme.colorScheme.surfaceContainerLow,
    contentColor: Color = LegadoTheme.colorScheme.onSurface,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val mistTokens = rememberReaderMistTokens()
    GlassCard(
        modifier = modifier
            .heightIn(min = 64.dp)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                this.contentDescription = contentDescription
            },
        cornerRadius = if (mistTokens != null) ReaderMistDimensions.controlCardRadius else 12.dp,
        onLongClick = onLongClick,
        onClick = onClick,
        containerColor = containerColor,
        contentColor = contentColor,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppIcon(icon, null)
            AnimatedTextLine(
                text = label,
                style = LegadoTheme.typography.bodySmall,
                maxLines = 2,
            )
        }
    }
}
