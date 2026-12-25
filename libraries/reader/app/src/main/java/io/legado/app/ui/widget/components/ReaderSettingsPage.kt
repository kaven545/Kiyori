package io.legado.app.ui.widget.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.ReaderMistDimensions
import io.legado.app.ui.theme.readerMistBackdrop
import io.legado.app.ui.theme.rememberReaderMistTokens

@Composable
private fun ReaderSettingsTopBar(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit,
) {
    val mistTokens = rememberReaderMistTokens()
    val barBg = mistTokens?.chromeFill ?: LegadoTheme.colorScheme.surface
    val barFg = LegadoTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().background(barBg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .heightIn(min = 52.dp).padding(start = if (onBack == null) 16.dp else 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.legado_md3_back), tint = barFg)
        }
        Text(
            title,
            Modifier.weight(1f).padding(vertical = 8.dp).semantics { heading() },
            style = LegadoTheme.typography.titleLarge,
            color = barFg,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
    HorizontalDivider(
        thickness = ReaderMistDimensions.outlineWidth,
        color = mistTokens?.chromeHairline ?: LegadoTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
    )
}

/** 与宿主设置同样的晨雾顶栏、连续晨雾画布、16dp内容边距；不持有任何业务状态。 */
@Composable
internal fun ReaderSettingsPage(
    title: String,
    onBack: (() -> Unit)? = null,
    bottomPadding: Dp = 0.dp,
    actions: @Composable RowScope.() -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val mistTokens = rememberReaderMistTokens()
    val rootModifier = if (mistTokens != null) {
        Modifier.fillMaxSize().readerMistBackdrop(mistTokens)
    } else {
        Modifier.fillMaxSize().background(
            if (LegadoTheme.isDark) LegadoTheme.colorScheme.background else LegadoTheme.colorScheme.surfaceContainer,
        )
    }
    Box(rootModifier) {
        Column(Modifier.fillMaxSize()) {
            ReaderSettingsTopBar(title = title, onBack = onBack, actions = actions)
            Box(Modifier.weight(1f).fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .imePadding(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 840.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding + 24.dp),
                    content = content)
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding()) {
            snackbarHost()
        }
    }
}

/** 支持 LazyColumn（动态条目或定向滚动）的统一设置页容器，视觉与 ReaderSettingsPage 完全一致。 */
@Composable
internal fun ReaderSettingsLazyPage(
    title: String,
    onBack: (() -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    bottomPadding: Dp = 0.dp,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    actions: @Composable RowScope.() -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val mistTokens = rememberReaderMistTokens()
    val rootModifier = if (mistTokens != null) {
        Modifier.fillMaxSize().readerMistBackdrop(mistTokens)
    } else {
        Modifier.fillMaxSize().background(
            if (LegadoTheme.isDark) LegadoTheme.colorScheme.background else LegadoTheme.colorScheme.surfaceContainer,
        )
    }
    Box(rootModifier) {
        Column(Modifier.fillMaxSize()) {
            ReaderSettingsTopBar(title = title, onBack = onBack, actions = actions)
            Box(Modifier.weight(1f).fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .imePadding(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding + 24.dp),
                    verticalArrangement = verticalArrangement,
                    content = content,
                )
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding()) {
            snackbarHost()
        }
    }
}
