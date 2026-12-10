package com.kiyori.feature.browser.chrome

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import java.net.URI
import java.util.Locale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.browser.WebSessionBrowserMenuIconBadge
import com.kiyori.feature.browser.WebSessionBrowserMenuTone
import com.kiyori.feature.browser.resolveColors
import com.kiyori.ui.common.icons.KiyoriActionIcons
import com.kiyori.ui.components.KiyoriBottomBarItem
import com.kiyori.ui.components.KiyoriBottomBarRow

@Composable
internal fun WebSessionBrowserMenuDrawer(
    isVisible: Boolean,
    isBookmarked: Boolean,
    canAddBookmark: Boolean,
    hasPage: Boolean,
    onAddBookmark: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenPlugins: () -> Unit,
    onOpenFloatingSniffer: () -> Unit,
    onOpenUserAgent: () -> Unit,
    onOpenNetworkLog: () -> Unit,
    onOpenDiagnosticLog: () -> Unit,
    onOpenFullscreen: () -> Unit,
    onOpenToolbox: () -> Unit,
    incognitoEnabled: Boolean,
    isIncognito: Boolean,
    onToggleIncognito: () -> Unit,
    onOpenPageSource: () -> Unit,
    onOpenAdMarking: () -> Unit,
    onOpenSiteConfig: () -> Unit,
    onOpenSettingsHome: () -> Unit,
    onExitBrowser: () -> Unit,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
    pageTitle: String = "",
    pageUrl: String = "",
    mediaCandidateCount: Int = 0,
    activeDownloadCount: Int = 0,
    onCopyCurrentUrl: (() -> Unit)? = null,
    onShareCurrentPage: (() -> Unit)? = null,
) {
    val menuTitle = stringResource(R.string.web_session_browser_menu_title)
    val reducedMotion = rememberKiyoriReducedMotion()

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val availableHeight = maxHeight
        AnimatedVisibility(
            visible = isVisible,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)),
            exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(kiyoriSurfaceColors().modalScrim)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onCollapse,
                    ),
            )
        }

        AnimatedVisibility(
            visible = isVisible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)) +
                slideInVertically(KiyoriMotion.standardEffectsSpec(reducedMotion)) { it / 4 },
            exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)) +
                slideOutVertically(KiyoriMotion.fastEffectsSpec(reducedMotion)) { it / 4 },
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = availableHeight)
                    .semantics {
                        contentDescription = menuTitle
                    },
                shape = KiyoriUiShapes.sheet,
                color = kiyoriSurfaceColors().sheet,
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 0.dp,
                shadowElevation = KiyoriSurfaceTokens.sheetElevation,
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .navigationBarsPadding()
                            .padding(
                                start = WEB_SESSION_BROWSER_MENU_START_PADDING_DP.dp,
                                top = WEB_SESSION_BROWSER_MENU_TOP_PADDING_DP.dp,
                                end = WEB_SESSION_BROWSER_MENU_END_PADDING_DP.dp,
                                bottom = 0.dp,
                            ),
                    verticalArrangement = Arrangement.spacedBy(WEB_SESSION_BROWSER_MENU_ROW_SPACING_DP.dp),
                ) {
                    val showQuickPageBar =
                        hasPage &&
                            pageUrl.isNotBlank() &&
                            !pageUrl.equals("about:blank", ignoreCase = true)
                    if (showQuickPageBar) {
                        BrowserMenuPageContextStrip(
                            pageTitle = pageTitle,
                            pageUrl = pageUrl,
                            isIncognito = isIncognito,
                            onCopyUrl = onCopyCurrentUrl,
                            onSharePage = onShareCurrentPage,
                        )
                    }
                    MenuRow(
                        MenuAction(
                            title =
                                stringResource(
                                    if (isBookmarked) {
                                        R.string.web_session_remove_bookmark
                                    } else {
                                        R.string.web_session_add_bookmark_tool
                                    },
                                ),
                            icon = if (isBookmarked) KiyoriActionIcons.bookmarked else KiyoriActionIcons.addBookmark,
                            selected = isBookmarked,
                            onClick = onAddBookmark,
                            enabled = canAddBookmark,
                            tone = WebSessionBrowserMenuTone.ADD_BOOKMARK,
                        ),
                        MenuAction(stringResource(R.string.web_session_bookmarks), KiyoriActionIcons.bookmarks, onOpenBookmarks, tone = WebSessionBrowserMenuTone.BOOKMARKS),
                        MenuAction(stringResource(R.string.web_session_history), KiyoriActionIcons.history, onOpenHistory, tone = WebSessionBrowserMenuTone.HISTORY),
                        MenuAction(
                            title = stringResource(R.string.web_session_downloads),
                            icon = KiyoriActionIcons.download,
                            onClick = onOpenDownloads,
                            tone = WebSessionBrowserMenuTone.DOWNLOADS,
                            badgeCount = activeDownloadCount,
                        ),
                        MenuAction(stringResource(R.string.web_session_plugins), KiyoriActionIcons.extensions, onOpenPlugins, tone = WebSessionBrowserMenuTone.PLUGINS),
                    )
                    MenuRow(
                        MenuAction(stringResource(R.string.web_session_user_agent), KiyoriActionIcons.userAgent, onOpenUserAgent, tone = WebSessionBrowserMenuTone.USER_AGENT),
                        MenuAction(
                            title = stringResource(R.string.web_session_floating_sniffer),
                            icon = KiyoriActionIcons.mediaDiscovery,
                            onClick = onOpenFloatingSniffer,
                            tone = WebSessionBrowserMenuTone.FLOATING_SNIFFER,
                            badgeCount = mediaCandidateCount,
                        ),
                        MenuAction(stringResource(R.string.web_session_network_log), KiyoriActionIcons.networkLog, onOpenNetworkLog, tone = WebSessionBrowserMenuTone.NETWORK_LOG),
                        MenuAction(stringResource(R.string.web_session_diagnostics), KiyoriActionIcons.diagnostics, onOpenDiagnosticLog, tone = WebSessionBrowserMenuTone.DIAGNOSTICS),
                        MenuAction(stringResource(R.string.web_session_browser_toolbox), KiyoriActionIcons.toolbox, onOpenToolbox, tone = WebSessionBrowserMenuTone.TOOLBOX),
                    )
                    MenuRow(
                        MenuAction(
                            stringResource(R.string.web_session_incognito_mode),
                            KiyoriActionIcons.incognito,
                            onToggleIncognito,
                            enabled = incognitoEnabled,
                            selected = isIncognito,
                            stateLabel = stringResource(if (isIncognito) R.string.enabled else R.string.disabled),
                            tone = WebSessionBrowserMenuTone.INCOGNITO,
                        ),
                        MenuAction("全屏模式", Icons.Outlined.Fullscreen, onOpenFullscreen, enabled = hasPage, tone = WebSessionBrowserMenuTone.READER_MODE),
                        MenuAction(stringResource(R.string.web_session_page_source), KiyoriActionIcons.source, onOpenPageSource, enabled = hasPage, tone = WebSessionBrowserMenuTone.PAGE_SOURCE),
                        MenuAction(stringResource(R.string.web_session_ad_marking), KiyoriActionIcons.adMarking, onOpenAdMarking, enabled = hasPage, tone = WebSessionBrowserMenuTone.AD_MARKING),
                        MenuAction(stringResource(R.string.web_session_site_config), KiyoriActionIcons.siteSettings, onOpenSiteConfig, enabled = hasPage, tone = WebSessionBrowserMenuTone.SITE_CONFIG),
                    )
                    KiyoriBottomBarRow(
                        windowInsets = WindowInsets(0, 0, 0, 0),
                        horizontalPadding = WEB_SESSION_BROWSER_MENU_BOTTOM_ROW_HORIZONTAL_PADDING_DP.dp,
                    ) {
                        BottomMenuAction(
                            title = stringResource(R.string.web_session_exit_browser),
                            iconResId = R.drawable.ic_kiyori_tool_power,
                            onClick = onExitBrowser,
                            tone = WebSessionBrowserMenuTone.EXIT_BROWSER,
                            weight = WEB_SESSION_BROWSER_MENU_BOTTOM_SIDE_SLOT_WEIGHT.toFloat(),
                        )
                        BottomMenuAction(
                            title = stringResource(R.string.collapse_verb),
                            iconResId = R.drawable.ic_kiyori_tool_collapse,
                            onClick = onCollapse,
                            tone = WebSessionBrowserMenuTone.COLLAPSE,
                            weight = WEB_SESSION_BROWSER_MENU_BOTTOM_CENTER_SLOT_WEIGHT.toFloat(),
                        )
                        BottomMenuAction(
                            title = stringResource(R.string.settings),
                            iconResId = R.drawable.ic_kiyori_tool_settings,
                            onClick = onOpenSettingsHome,
                            tone = WebSessionBrowserMenuTone.SETTINGS,
                            weight = WEB_SESSION_BROWSER_MENU_BOTTOM_SIDE_SLOT_WEIGHT.toFloat(),
                        )
                    }
                }
            }
        }
    }
}

private data class MenuAction(
    val title: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
    val tone: WebSessionBrowserMenuTone,
    val selected: Boolean? = null,
    val stateLabel: String? = null,
    val badgeCount: Int = 0,
)

@Composable
private fun BrowserMenuPageContextStrip(
    pageTitle: String,
    pageUrl: String,
    isIncognito: Boolean,
    onCopyUrl: (() -> Unit)?,
    onSharePage: (() -> Unit)?,
) {
    val hostText =
        runCatching { URI(pageUrl.trim()).host?.lowercase(Locale.ROOT) }
            .getOrNull()
            ?.takeIf(String::isNotBlank)
            ?: pageUrl
    val isHttps = pageUrl.startsWith("https://", ignoreCase = true)
    val greenColors = KiyoriSemanticTone.GREEN.resolveColors()
    val purpleColors = KiyoriSemanticTone.PURPLE.resolveColors()
    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = when {
                    isIncognito -> KiyoriActionIcons.incognito
                    isHttps -> Icons.Outlined.Lock
                    else -> Icons.Outlined.Public
                },
                contentDescription = null,
                tint = when {
                    isIncognito -> purpleColors.icon
                    isHttps -> greenColors.icon
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(16.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pageTitle.ifBlank { hostText },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = hostText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            onCopyUrl?.let { copy ->
                IconButton(onClick = copy, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = "复制当前链接",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
            onSharePage?.let { share ->
                IconButton(onClick = share, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = "分享当前网页",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MenuRow(vararg actions: MenuAction) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        actions.forEach { action ->
            MenuCell(action)
        }
    }
}

@Composable
private fun RowScope.MenuCell(action: MenuAction) {
    Column(
        modifier = Modifier
            .weight(1f)
            .padding(
                horizontal = WEB_SESSION_BROWSER_MENU_CELL_HORIZONTAL_PADDING_DP.dp,
                vertical = WEB_SESSION_BROWSER_MENU_CELL_VERTICAL_PADDING_DP.dp,
            )
            .clickable(enabled = action.enabled, role = Role.Button, onClick = action.onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = action.title
                role = Role.Button
                action.selected?.let { selected = it }
                action.stateLabel?.let { stateDescription = it }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(WEB_SESSION_BROWSER_MENU_ICON_LABEL_SPACING_DP.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            WebSessionBrowserMenuIconBadge(
                imageVector = action.icon,
                tone = action.tone,
                contentDescription = null,
                containerSize = WEB_SESSION_BROWSER_MENU_ICON_CONTAINER_SIZE_DP.dp,
                iconSize = WEB_SESSION_BROWSER_MENU_ICON_SIZE_DP.dp,
                shape = KiyoriUiShapes.control,
                enabled = action.enabled,
                selected = action.selected == true,
            )
            if (action.badgeCount > 0) {
                val badgeColors = action.tone.resolveColors()
                val label = if (action.badgeCount > 99) "99+" else action.badgeCount.toString()
                Surface(
                    shape = CircleShape,
                    color = badgeColors.icon,
                    modifier = Modifier.align(Alignment.TopEnd),
                ) {
                    Text(
                        text = label,
                        color = MaterialTheme.colorScheme.surface,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
        }
        Text(
            text = action.title,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (action.enabled) 1f else 0.38f),
            modifier = Modifier.heightIn(min = WEB_SESSION_BROWSER_MENU_LABEL_HEIGHT_DP.dp),
        )
    }
}

@Composable
internal fun RowScope.BottomMenuAction(
    title: String,
    iconResId: Int,
    onClick: () -> Unit,
    tone: WebSessionBrowserMenuTone,
    weight: Float = 1f,
) {
    val colors = tone.resolveColors()
    KiyoriBottomBarItem(title, onClick, weight = weight, iconSize = WEB_SESSION_BROWSER_MENU_BOTTOM_ACTION_WIDTH_DP.dp) { modifier ->
        Box(modifier, contentAlignment = Alignment.Center) {
            Surface(
                modifier = Modifier.size(WEB_SESSION_BROWSER_MENU_BOTTOM_ACTION_WIDTH_DP.dp, WEB_SESSION_BROWSER_MENU_BOTTOM_ACTION_HEIGHT_DP.dp),
                shape = CircleShape,
                color = colors.container,
                contentColor = colors.content,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(iconResId),
                        contentDescription = null,
                        tint = colors.icon,
                        modifier = Modifier.size(WEB_SESSION_BROWSER_MENU_BOTTOM_ICON_SIZE_DP.dp),
                    )
                }
            }
        }
    }
}
