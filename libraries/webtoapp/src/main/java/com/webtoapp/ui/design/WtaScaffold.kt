package com.webtoapp.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FabPosition
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.webtoapp.core.i18n.Strings
import com.webtoapp.embedded.LocalWtaScaffoldConsumeInsets
import com.webtoapp.embedded.WebToAppDesign

/**
 * 与 Kiyori 页面壳规范完全对齐的页面容器：
 * - 普通顶栏固定 `surface` 纯色表面与 `0.5dp` 细分割线，滚动不叠加色偏；
 * - 左上角返回采用 Kiyori `TopBarIconButton`（48dp 命中区、22dp Outlined 箭头）；
 * - `canSwipeBack` 为 false 时严格禁用侧滑离场，避免构建/保存等受保护页面滑出却被拦截。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WtaScreen(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    snackbarHostState: SnackbarHostState? = null,
    onBack: (() -> Unit)? = null,
    canSwipeBack: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.background,
    actions: @Composable RowScope.() -> Unit = {},
    titleContent: (@Composable () -> Unit)? = null,
    bottomBar: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    floatingActionButtonPosition: FabPosition = FabPosition.End,
    contentPadding: PaddingValues = PaddingValues(),
    content: @Composable BoxScope.(PaddingValues) -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    val useHostMistBackdrop = WebToAppDesign.isInstalled
    val effectiveContainerColor = if (useHostMistBackdrop) Color.Transparent else containerColor

    val scaffoldContent: @Composable () -> Unit = {
        Scaffold(
            modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = effectiveContainerColor,
            snackbarHost = {
                snackbarHostState?.let { state ->
                    SnackbarHost(hostState = state) { data ->
                        WtaSnackbar(
                            message = data.visuals.message,
                            actionLabel = data.visuals.actionLabel,
                            onAction = if (data.visuals.actionLabel != null) {
                                { data.performAction() }
                            } else {
                                null
                            },
                            onDismiss = { data.dismiss() },
                        )
                    }
                }
            },
            topBar = {
                WtaTopBar(
                    title = title,
                    subtitle = subtitle,
                    onBack = onBack,
                    actions = actions,
                    titleContent = titleContent,
                    scrollBehavior = scrollBehavior,
                )
            },
            bottomBar = bottomBar,
            floatingActionButton = floatingActionButton,
            floatingActionButtonPosition = floatingActionButtonPosition,
        ) { padding ->
            val consumeInsets = LocalWtaScaffoldConsumeInsets.current
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (useHostMistBackdrop) Modifier else Modifier.background(containerColor))
                    .padding(padding)
                    .then(if (consumeInsets) Modifier.consumeWindowInsets(padding) else Modifier)
                    .padding(contentPadding),
            ) {
                // 外层 Box 已完整消费 Scaffold 的顶栏/底栏/系统栏内边距，
                // 向子内容传递零边距，避免上游页面再次 `.padding(padding)` 造成顶栏下方大片空白。
                content(PaddingValues(0.dp))
            }
        }
    }

    val screenContent: @Composable () -> Unit = {
        if (useHostMistBackdrop) {
            WebToAppDesign.MistPageBackdrop(modifier = Modifier.fillMaxSize()) {
                scaffoldContent()
            }
        } else {
            scaffoldContent()
        }
    }

    if (onBack != null && canSwipeBack) {
        WtaSwipeBackContainer(onBack = onBack, enabled = true) {
            screenContent()
        }
    } else {
        screenContent()
    }
}

@Composable
private fun WtaSnackbar(
    message: String,
    actionLabel: String?,
    onAction: (() -> Unit)?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Snackbar(
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(WtaRadius.Control),
        containerColor = colors.inverseSurface,
        contentColor = colors.inverseOnSurface,
        actionContentColor = colors.inversePrimary,
        dismissActionContentColor = colors.inverseOnSurface.copy(alpha = 0.7f),
        action = if (actionLabel != null && onAction != null) {
            {
                TextButton(
                    onClick = onAction,
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.inversePrimary),
                ) { Text(actionLabel) }
            }
        } else {
            null
        },
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WtaTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    titleContent: (@Composable () -> Unit)? = null,
    scrollBehavior: TopAppBarScrollBehavior? = null,
) {
    if (WebToAppDesign.isInstalled) {
        WebToAppDesign.CompactTopBar(
            title = title,
            subtitle = subtitle,
            onBack = onBack,
            titleContent = titleContent,
            actions = actions,
            modifier = modifier,
        )
        return
    }
    val surfaceColor = MaterialTheme.colorScheme.surface
    Column(modifier = modifier.background(surfaceColor)) {
        TopAppBar(
            title = {
                if (titleContent != null) {
                    titleContent()
                } else if (subtitle.isNullOrBlank()) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() },
                    )
                } else {
                    Column(horizontalAlignment = Alignment.Start) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            navigationIcon = {
                if (onBack != null) {
                    if (WebToAppDesign.isInstalled) {
                        WebToAppDesign.TopBarIconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = Strings.back,
                            )
                        }
                    } else {
                        WtaIconButton(
                            onClick = onBack,
                            icon = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = Strings.back,
                        )
                    }
                }
            },
            actions = {
                if (WebToAppDesign.isInstalled) {
                    WebToAppDesign.TopBarActions(content = actions)
                } else {
                    actions()
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = surfaceColor,
                scrolledContainerColor = surfaceColor,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
                navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            scrollBehavior = scrollBehavior,
        )
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        )
    }
}
