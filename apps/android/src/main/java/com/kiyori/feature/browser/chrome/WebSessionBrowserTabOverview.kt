package com.kiyori.feature.browser.chrome

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBrowserTab
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.runtime.browser.browser.BROWSER_TAB_THUMBNAIL_ASPECT_RATIO
import com.kiyori.runtime.browser.browser.WebSessionIncognitoAvailability
import com.kiyori.runtime.browser.browser.WebSessionProfile
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBar
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBarItem
import com.kiyori.ui.components.KiyoriPrimaryButton
import com.kiyori.ui.components.rememberKiyoriFloatingBottomBarClearance
import java.net.URI
import kotlinx.coroutines.delay

@Composable
internal fun WebSessionBrowserTabOverview(
    isVisible: Boolean,
    tabs: List<WebSessionBrowserTab>,
    selectedProfile: WebSessionProfile,
    incognitoAvailability: WebSessionIncognitoAvailability,
    columnCount: Int,
    onDismissRequest: () -> Unit,
    onHidden: () -> Unit,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNewTab: () -> Unit,
    onCloseAllTabs: () -> Unit,
    onProfileChange: (WebSessionProfile) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    LaunchedEffect(isVisible, reducedMotion) {
        if (!isVisible) {
            if (!reducedMotion) delay(KiyoriMotion.DURATION_SHORT_MS.toLong())
            onHidden()
        }
    }

    val normalCount = tabs.count { tab -> tab.profile == WebSessionProfile.NORMAL }
    val incognitoCount = tabs.count { tab -> tab.profile == WebSessionProfile.INCOGNITO }
    val visibleTabs = tabs.filter { tab -> tab.profile == selectedProfile }
    val selectedProfileTone = resolveWebSessionBrowserProfileTone(selectedProfile)
    val selectedProfileColors = selectedProfileTone.resolveColors()
    val canUseSelectedProfile =
        selectedProfile == WebSessionProfile.NORMAL || incognitoAvailability.isAvailable

    AnimatedVisibility(
        visible = isVisible,
        modifier = modifier.fillMaxSize(),
        enter =
            fadeIn(KiyoriMotion.standardEffectsSpec(reducedMotion)) +
                slideInVertically(KiyoriMotion.standardEffectsSpec(reducedMotion)) { fullHeight -> fullHeight / 24 },
        exit =
            fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)) +
                slideOutVertically(KiyoriMotion.fastEffectsSpec(reducedMotion)) { fullHeight -> fullHeight / 30 },
    ) {
        val mistColors = kiyoriMistBackdropColors()
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
        ) {
            Column(modifier = Modifier.fillMaxSize().kiyoriMistBackdrop(mistColors)) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(
                                WindowInsets.safeDrawing.only(
                                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                                ),
                            )
                            .padding(horizontal = 18.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    WindowProfileSelector(
                        profile = WebSessionProfile.NORMAL,
                        title = stringResource(R.string.web_session_normal_window),
                        count = normalCount,
                        selected = selectedProfile == WebSessionProfile.NORMAL,
                        enabled = true,
                        onClick = { onProfileChange(WebSessionProfile.NORMAL) },
                        modifier = Modifier.weight(1f),
                    )
                    WindowProfileSelector(
                        profile = WebSessionProfile.INCOGNITO,
                        title = stringResource(R.string.web_session_incognito_title),
                        count = incognitoCount,
                        selected = selectedProfile == WebSessionProfile.INCOGNITO,
                        enabled = incognitoAvailability.isAvailable,
                        onClick = { onProfileChange(WebSessionProfile.INCOGNITO) },
                        modifier = Modifier.weight(1f),
                    )
                }

                if (!incognitoAvailability.isAvailable) {
                    IncognitoAvailabilityNotice(
                        availability = incognitoAvailability,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp),
                    )
                }

                when {
                    !canUseSelectedProfile ->
                        BrowserTabEmptyState(
                            icon = Icons.Filled.VisibilityOff,
                            tone = selectedProfileTone,
                            title = stringResource(R.string.web_session_incognito_unavailable),
                            description = incognitoAvailability.description(),
                            modifier = Modifier.weight(1f),
                        )

                    visibleTabs.isEmpty() ->
                        BrowserTabEmptyState(
                            icon =
                                if (selectedProfile == WebSessionProfile.INCOGNITO) {
                                    Icons.Filled.VisibilityOff
                                } else {
                                    Icons.Filled.Language
                                },
                            tone = selectedProfileTone,
                            title =
                                stringResource(
                                    R.string.web_session_no_profile_tabs,
                                    selectedProfile.displayName(),
                                ),
                            description = null,
                            actionLabel = stringResource(R.string.web_session_new_tab),
                            onAction = onNewTab,
                            modifier = Modifier.weight(1f),
                        )

                    else -> {
                        val bottomClearance = rememberKiyoriFloatingBottomBarClearance()
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(columnCount.coerceAtLeast(1)),
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .windowInsetsPadding(
                                            WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal),
                                        ),
                                contentPadding = PaddingValues(start = 18.dp, top = 10.dp, end = 18.dp, bottom = 10.dp + bottomClearance),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                itemsIndexed(
                                    items = visibleTabs,
                                    key = { _, tab -> tab.sessionId },
                                ) { index, tab ->
                                    BrowserTabOverviewCard(
                                        tabNumber = index + 1,
                                        tab = tab,
                                        onSelect = { onSelectTab(tab.sessionId) },
                                        onClose = { onCloseTab(tab.sessionId) },
                                    )
                                }
                            }
                            KiyoriFloatingCapsuleBottomBar(
                                modifier = Modifier.align(Alignment.BottomCenter),
                                windowInsets =
                                    WindowInsets.navigationBars
                                        .union(WindowInsets.displayCutout)
                                        .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                            ) {
                                TabOverviewBottomAction(
                                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                                    label = "返回",
                                    contentDescription = stringResource(R.string.web_session_back),
                                    enabled = true,
                                    onClick = onDismissRequest,
                                )
                                KiyoriFloatingCapsuleBottomBarItem(
                                    contentDescription = stringResource(R.string.web_session_new_tab),
                                    label = "新建窗口",
                                    onClick = onNewTab,
                                    enabled = canUseSelectedProfile,
                                    selected = canUseSelectedProfile,
                                    contentColor = if (canUseSelectedProfile) {
                                        selectedProfileColors.icon
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    selectedPillColor = selectedProfileColors.container.copy(alpha = 0.72f),
                                    iconSize = 21.dp,
                                ) { modifier ->
                                    Icon(
                                        imageVector = Icons.Outlined.Add,
                                        contentDescription = null,
                                        modifier = modifier,
                                    )
                                }
                                TabOverviewBottomAction(
                                    icon = Icons.Outlined.DeleteSweep,
                                    label = "关闭全部",
                                    contentDescription = stringResource(R.string.web_session_clear_profile_tabs),
                                    enabled = visibleTabs.isNotEmpty(),
                                    onClick = onCloseAllTabs,
                                    isError = true,
                                )
                            }
                        }
                    }
                }

                if (visibleTabs.isEmpty() || !canUseSelectedProfile) {
                    KiyoriFloatingCapsuleBottomBar(
                        windowInsets =
                            WindowInsets.navigationBars
                                .union(WindowInsets.displayCutout)
                                .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                    ) {
                        TabOverviewBottomAction(
                            icon = Icons.AutoMirrored.Outlined.ArrowBack,
                            label = "返回",
                            contentDescription = stringResource(R.string.web_session_back),
                            enabled = true,
                            onClick = onDismissRequest,
                        )
                        KiyoriFloatingCapsuleBottomBarItem(
                            contentDescription = stringResource(R.string.web_session_new_tab),
                            label = "新建窗口",
                            onClick = onNewTab,
                            enabled = canUseSelectedProfile,
                            selected = canUseSelectedProfile,
                            contentColor = if (canUseSelectedProfile) {
                                selectedProfileColors.icon
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            selectedPillColor = selectedProfileColors.container.copy(alpha = 0.72f),
                            iconSize = 21.dp,
                        ) { modifier ->
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = null,
                                modifier = modifier,
                            )
                        }
                        TabOverviewBottomAction(
                            icon = Icons.Outlined.DeleteSweep,
                            label = "关闭全部",
                            contentDescription = stringResource(R.string.web_session_clear_profile_tabs),
                            enabled = visibleTabs.isNotEmpty(),
                            onClick = onCloseAllTabs,
                            isError = true,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WindowProfileSelector(
    profile: WebSessionProfile,
    title: String,
    count: Int,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tone = resolveWebSessionBrowserProfileTone(profile)
    val colors = tone.resolveColors()
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier =
            modifier
                .heightIn(min = 48.dp)
                .kiyoriPressScale(interaction, enabled = enabled)
                .clip(KiyoriUiShapes.control)
                .clickable(
                    enabled = enabled,
                    interactionSource = interaction,
                    indication = ripple(),
                    role = Role.Tab,
                    onClick = onClick,
                )
                .padding(top = 4.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(34.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color =
                    when {
                        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        selected -> colors.icon
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                modifier = Modifier.weight(1f, fill = false),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color =
                    when {
                        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        selected -> colors.icon
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                modifier = Modifier.padding(start = 7.dp),
                maxLines = 1,
            )
        }
        Box(
            modifier =
                Modifier
                    .width(48.dp)
                    .height(if (selected) 3.dp else 2.dp)
                    .background(
                        color =
                            when {
                                !enabled ->
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                selected -> colors.icon
                                else -> colors.icon.copy(alpha = 0.32f)
                            },
                        shape = CircleShape,
                    ),
        )
    }
}

@Composable
private fun IncognitoAvailabilityNotice(
    availability: WebSessionIncognitoAvailability,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.62f),
    ) {
        Text(
            text = availability.description(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
        )
    }
}

@Composable
private fun BrowserTabEmptyState(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tone: KiyoriSemanticTone,
    title: String,
    description: String?,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = tone.resolveColors()
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = colors.container,
            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, colors.icon.copy(alpha = 0.30f)),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.icon,
                modifier = Modifier.padding(16.dp).size(34.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 14.dp),
        )
        if (!description.isNullOrBlank()) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            Spacer(modifier = Modifier.height(16.dp))
            KiyoriPrimaryButton(
                text = actionLabel,
                icon = Icons.Outlined.Add,
                onClick = onAction,
            )
        }
    }
}

@Composable
private fun BrowserTabOverviewCard(
    tabNumber: Int,
    tab: WebSessionBrowserTab,
    onSelect: () -> Unit,
    onClose: () -> Unit,
) {
    val profileTone = resolveWebSessionBrowserProfileTone(tab.profile)
    val profileColors = profileTone.resolveColors()
    val mistColors = kiyoriMistBackdropColors()
    val cardInteraction = remember { MutableInteractionSource() }
    val closeInteraction = remember { MutableInteractionSource() }
    val closeDescription = stringResource(R.string.close)
    val borderColor =
        if (tab.isActive) {
            profileColors.icon
        } else {
            mistColors.cardHairline
        }
    val thumbnail =
        remember(tab.thumbnail, tab.thumbnailUpdatedAt) {
            tab.thumbnail?.asImageBitmap()
        }

    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .kiyoriPressScale(cardInteraction)
                .clip(KiyoriUiShapes.card)
                .clickable(
                    interactionSource = cardInteraction,
                    indication = ripple(),
                    role = Role.Button,
                    onClick = onSelect,
                ),
        shape = KiyoriUiShapes.card,
        color =
            if (tab.isActive) {
                profileColors.container.copy(alpha = 0.42f)
            } else {
                mistColors.cardFill
            },
        border = BorderStroke(if (tab.isActive) 1.5.dp else KiyoriSurfaceTokens.outlineWidth, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(BROWSER_TAB_THUMBNAIL_ASPECT_RATIO)
                        .background(profileColors.container.copy(alpha = 0.38f)),
                contentAlignment = Alignment.Center,
            ) {
                if (thumbnail != null) {
                    Image(
                        bitmap = thumbnail,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                } else {
                    BrowserTabIdentity(tab = tab)
                }
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp).size(28.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.68f),
                    contentColor = Color.White,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = tabNumber.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                // 外层保持完整 48dp 无障碍点击区，内层呈现 32dp 圆形关闭徽章避免被裁切。
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = closeInteraction,
                                indication = ripple(bounded = true),
                                role = Role.Button,
                                onClick = onClose,
                            )
                            .semantics {
                                contentDescription = closeDescription
                                role = Role.Button
                            },
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        modifier = Modifier.kiyoriPressScale(closeInteraction).size(32.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.68f),
                        contentColor = Color.White,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = tab.title.ifBlank { stringResource(R.string.web_session_new_tab) },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = tab.url.ifBlank { "about:blank" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun BrowserTabIdentity(tab: WebSessionBrowserTab) {
    val identity = remember(tab.title, tab.url) { tabIdentity(tab) }
    val colors = resolveWebSessionBrowserProfileTone(tab.profile).resolveColors()
    Surface(
        modifier = Modifier.size(58.dp),
        shape = CircleShape,
        color = colors.container,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = identity,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = colors.content,
            )
        }
    }
}

internal fun resolveWebSessionBrowserProfileTone(
    profile: WebSessionProfile,
): KiyoriSemanticTone =
    when (profile) {
        WebSessionProfile.NORMAL -> KiyoriSemanticTone.BLUE
        WebSessionProfile.INCOGNITO -> KiyoriSemanticTone.PURPLE
    }

@Composable
private fun WebSessionProfile.displayName(): String =
    when (this) {
        WebSessionProfile.NORMAL -> stringResource(R.string.web_session_normal_window)
        WebSessionProfile.INCOGNITO -> stringResource(R.string.web_session_incognito_title)
    }

@Composable
private fun WebSessionIncognitoAvailability.description(): String =
    when (this) {
        WebSessionIncognitoAvailability.AVAILABLE ->
            stringResource(R.string.web_session_incognito_ai_notice)
        WebSessionIncognitoAvailability.UNSUPPORTED ->
            stringResource(R.string.web_session_incognito_unavailable_summary)
        WebSessionIncognitoAvailability.PROFILE_RESET_FAILED ->
            stringResource(R.string.web_session_incognito_reset_failed)
    }

private fun tabIdentity(tab: WebSessionBrowserTab): String {
    val source =
        runCatching { URI(tab.url).host }
            .getOrNull()
            ?.takeIf { host -> host.isNotBlank() }
            ?: tab.title
    return source.trim().firstOrNull()?.uppercaseChar()?.toString()
        ?: "K"
}

@Composable
private fun RowScope.TabOverviewBottomAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    isError: Boolean = false,
) {
    val tone = if (isError) KiyoriSemanticTone.RED else KiyoriSemanticTone.BLUE
    val colors = tone.resolveColors()
    KiyoriFloatingCapsuleBottomBarItem(
        contentDescription = contentDescription,
        label = label,
        enabled = enabled,
        onClick = onClick,
        contentColor = if (isError) colors.icon else MaterialTheme.colorScheme.onSurface,
        iconSize = 20.dp,
    ) { modifier ->
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = modifier,
        )
    }
}
