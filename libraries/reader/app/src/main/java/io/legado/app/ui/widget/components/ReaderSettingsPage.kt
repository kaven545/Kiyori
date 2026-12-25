package io.legado.app.ui.widget.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.legado.app.R
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.ReaderMistDimensions
import io.legado.app.ui.theme.readerMistBackdrop
import io.legado.app.ui.theme.rememberReaderMistTokens

@Composable
private fun ReaderSettingsTopBar(
    title: String,
    onBack: (() -> Unit)?,
    scrolledFraction: Float = 0f,
    actions: @Composable RowScope.() -> Unit,
) {
    val mistTokens = rememberReaderMistTokens()
    // 嵌入晨雾模式下静止时透出连续画布消除状态栏色带，内容开始滚动后平滑浮现半透顶栏与底部分割线。
    val barBg = if (mistTokens != null) {
        lerp(Color.Transparent, mistTokens.chromeFill, scrolledFraction)
    } else {
        LegadoTheme.colorScheme.surface
    }
    val dividerColor = if (mistTokens != null) {
        lerp(Color.Transparent, mistTokens.chromeHairline, scrolledFraction)
    } else {
        LegadoTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    }
    val barFg = LegadoTheme.colorScheme.onSurface
    val titleStyle = if (mistTokens != null) {
        LegadoTheme.typography.titleLarge.copy(
            fontSize = 19.sp,
            fontWeight = FontWeight.SemiBold,
        )
    } else {
        LegadoTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
    }
    Row(
        Modifier.fillMaxWidth().background(barBg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .heightIn(min = ReaderMistDimensions.topBarMinHeight)
            .padding(
                start = if (onBack == null) 16.dp else 8.dp,
                end = 16.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(ReaderMistDimensions.touchTargetMin),
            ) {
                if (mistTokens != null) {
                    Box(
                        modifier = Modifier
                            .size(ReaderMistDimensions.topBarIconButtonVisualSize)
                            .clip(CircleShape)
                            .background(mistTokens.chromeFill)
                            .border(
                                ReaderMistDimensions.outlineWidth,
                                mistTokens.chromeHairline,
                                CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.legado_md3_back),
                            tint = barFg,
                            modifier = Modifier.size(ReaderMistDimensions.topBarIconSize),
                        )
                    }
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.legado_md3_back),
                        tint = barFg,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
        }
        Text(
            title,
            Modifier.weight(1f).padding(vertical = 8.dp).semantics { heading() },
            style = titleStyle,
            color = barFg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
    HorizontalDivider(
        thickness = ReaderMistDimensions.outlineWidth,
        color = dividerColor,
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
    val scrollState = rememberScrollState()
    val scrollThresholdPx = with(LocalDensity.current) { 24.dp.toPx() }.coerceAtLeast(1f)
    val scrolledFraction by remember(scrollState, scrollThresholdPx) {
        derivedStateOf { (scrollState.value / scrollThresholdPx).coerceIn(0f, 1f) }
    }
    val rootModifier = if (mistTokens != null) {
        Modifier.fillMaxSize().readerMistBackdrop(mistTokens)
    } else {
        Modifier.fillMaxSize().background(
            if (LegadoTheme.isDark) LegadoTheme.colorScheme.background else LegadoTheme.colorScheme.surfaceContainer,
        )
    }
    Box(rootModifier) {
        Column(Modifier.fillMaxSize()) {
            ReaderSettingsTopBar(
                title = title,
                onBack = onBack,
                scrolledFraction = scrolledFraction,
                actions = actions,
            )
            Box(Modifier.weight(1f).fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .imePadding(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 840.dp).fillMaxWidth().verticalScroll(scrollState)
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
    val scrollThresholdPx = with(LocalDensity.current) { 24.dp.toPx() }.coerceAtLeast(1f)
    val scrolledFraction by remember(listState, scrollThresholdPx) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) 1f
            else (listState.firstVisibleItemScrollOffset / scrollThresholdPx).coerceIn(0f, 1f)
        }
    }
    val rootModifier = if (mistTokens != null) {
        Modifier.fillMaxSize().readerMistBackdrop(mistTokens)
    } else {
        Modifier.fillMaxSize().background(
            if (LegadoTheme.isDark) LegadoTheme.colorScheme.background else LegadoTheme.colorScheme.surfaceContainer,
        )
    }
    Box(rootModifier) {
        Column(Modifier.fillMaxSize()) {
            ReaderSettingsTopBar(
                title = title,
                onBack = onBack,
                scrolledFraction = scrolledFraction,
                actions = actions,
            )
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
