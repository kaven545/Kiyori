package com.kiyori.app.ai.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.platform.accounts.kiyori.AccountView
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard

/** Shared visual components for the account directory and provider detail heroes; owns no account state. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KiyoriAccountCompactIdentityCard(
    view: AccountView,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
) {
    val colors = LocalKiyoriSettingsColors.current
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.card)
            .clickable(role = Role.Button, onClick = onClick),
        shape = KiyoriUiShapes.card,
        color = colors.cardBackground,
        contentColor = colors.primaryText,
    ) {
        if (view.uid != null) {
            val displayName = view.nickname?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.kiyori_account_title)
            val initial = displayName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "K"
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier.size(52.dp).clip(CircleShape).background(scheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = initial,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onPrimary,
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AccountStatusPill(
                            text = stringResource(accountStatus(view.state)),
                            style = accountStateBadgeStyle(view.state),
                        )
                    }
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.mutedIcon,
                    modifier = Modifier.size(20.dp),
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = Icons.Outlined.Shield,
                    tone = KiyoriSemanticTone.GREEN,
                    contentDescription = null,
                    containerSize = 48.dp,
                    iconSize = 26.dp,
                    toneIsAuthoritative = true,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = stringResource(R.string.kiyori_account_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    AccountStatusPill(
                        text = stringResource(
                            if (loading) {
                                R.string.kiyori_account_connection_status_loading
                            } else {
                                R.string.kiyori_account_status_signed_out
                            },
                        ),
                        style = AccountBadgeStyle.NEUTRAL,
                    )
                    Text(
                        text = stringResource(
                            when {
                                loading -> R.string.kiyori_account_summary
                                view.configured -> R.string.kiyori_account_summary
                                else -> R.string.kiyori_account_unconfigured
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.mutedIcon,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/** Unified section header and single grouped settings card for account services. */
@Composable
internal fun KiyoriAccountDirectoryGroup(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Column(modifier = modifier.fillMaxWidth()) {
        if (title.isNotBlank()) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.accent,
                modifier = Modifier
                    .padding(start = 22.dp, end = 22.dp, top = 16.dp, bottom = 6.dp)
                    .semantics { heading() },
            )
        }
        KiyoriSettingsGroupCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            content = content,
        )
    }
}

@Composable
internal fun KiyoriAccountDirectoryDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 68.dp, end = 16.dp),
        color = LocalKiyoriSettingsColors.current.divider,
        thickness = 0.6.dp,
    )
}

@Composable
internal fun KiyoriAccountDirectoryRow(
    title: String,
    subtitle: String,
    statusText: String,
    statusStyle: AccountBadgeStyle,
    icon: ImageVector,
    iconTone: KiyoriSemanticTone,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    KiyoriAccountDirectoryRowLayout(
        title = title,
        subtitle = subtitle,
        statusText = statusText,
        statusStyle = statusStyle,
        onClick = onClick,
        modifier = modifier,
        badge = {
            KiyoriSemanticIconBadge(
                imageVector = icon,
                tone = iconTone,
                contentDescription = null,
                containerSize = 40.dp,
                iconSize = 22.dp,
                toneIsAuthoritative = true,
            )
        },
    )
}

@Composable
internal fun KiyoriAccountDirectoryRow(
    title: String,
    subtitle: String,
    statusText: String,
    statusStyle: AccountBadgeStyle,
    painter: Painter,
    iconTone: KiyoriSemanticTone,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    KiyoriAccountDirectoryRowLayout(
        title = title,
        subtitle = subtitle,
        statusText = statusText,
        statusStyle = statusStyle,
        onClick = onClick,
        modifier = modifier,
        badge = {
            KiyoriSemanticIconBadge(
                painter = painter,
                tone = iconTone,
                contentDescription = null,
                containerSize = 40.dp,
                iconSize = 22.dp,
            )
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KiyoriAccountDirectoryRowLayout(
    title: String,
    subtitle: String,
    statusText: String,
    statusStyle: AccountBadgeStyle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: @Composable () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 66.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        val compact = maxWidth < 324.dp || fontScale > 1.15f
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            badge()
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                if (compact) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.primaryText,
                        )
                        AccountStatusPill(text = statusText, style = statusStyle)
                    }
                } else {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primaryText,
                    )
                }
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
            }
            if (!compact) {
                AccountStatusPill(text = statusText, style = statusStyle)
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.mutedIcon,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
internal fun KiyoriAccountFooterNote(
    text: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Lock,
            contentDescription = null,
            tint = colors.mutedIcon,
            modifier = Modifier.padding(top = 1.dp).size(15.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryText,
        )
    }
}

@Composable
internal fun KiyoriAccountNavigationCard(
    title: String,
    description: String,
    icon: ImageVector,
    iconTone: KiyoriSemanticTone,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.card)
            .clickable(role = Role.Button, onClick = onClick),
        shape = KiyoriUiShapes.card,
        color = colors.cardBackground,
        contentColor = colors.primaryText,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = icon,
                tone = iconTone,
                contentDescription = null,
                containerSize = 44.dp,
                iconSize = 24.dp,
                toneIsAuthoritative = true,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.mutedIcon,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
internal fun KiyoriConnectedAccountSummaryCard(
    title: String,
    subtitle: String,
    statusText: String,
    statusStyle: AccountBadgeStyle,
    icon: ImageVector,
    iconTone: KiyoriSemanticTone,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    KiyoriSettingsGroupCard(modifier = modifier.fillMaxWidth()) {
        KiyoriAccountDirectoryRow(
            title = title,
            subtitle = subtitle,
            statusText = statusText,
            statusStyle = statusStyle,
            icon = icon,
            iconTone = iconTone,
            onClick = onClick,
        )
    }
}

@Composable
internal fun ConnectedAccountDetailHero(
    icon: ImageVector,
    iconTone: KiyoriSemanticTone,
    title: String,
    subtitle: String,
    statusText: String,
    statusStyle: AccountBadgeStyle,
    modifier: Modifier = Modifier,
    supportingContent: @Composable ColumnScope.() -> Unit = {},
) {
    ConnectedAccountDetailHeroLayout(
        title = title,
        subtitle = subtitle,
        statusText = statusText,
        statusStyle = statusStyle,
        modifier = modifier,
        badge = {
            KiyoriSemanticIconBadge(
                imageVector = icon,
                tone = iconTone,
                contentDescription = null,
                containerSize = 48.dp,
                iconSize = 26.dp,
                toneIsAuthoritative = true,
            )
        },
        supportingContent = supportingContent,
    )
}

@Composable
internal fun ConnectedAccountDetailHero(
    painter: Painter,
    iconTone: KiyoriSemanticTone,
    title: String,
    subtitle: String,
    statusText: String,
    statusStyle: AccountBadgeStyle,
    modifier: Modifier = Modifier,
    supportingContent: @Composable ColumnScope.() -> Unit = {},
) {
    ConnectedAccountDetailHeroLayout(
        title = title,
        subtitle = subtitle,
        statusText = statusText,
        statusStyle = statusStyle,
        modifier = modifier,
        badge = {
            KiyoriSemanticIconBadge(
                painter = painter,
                tone = iconTone,
                contentDescription = null,
                containerSize = 48.dp,
                iconSize = 26.dp,
            )
        },
        supportingContent = supportingContent,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectedAccountDetailHeroLayout(
    title: String,
    subtitle: String,
    statusText: String,
    statusStyle: AccountBadgeStyle,
    modifier: Modifier = Modifier,
    badge: @Composable () -> Unit,
    supportingContent: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = colors.cardBackground,
        contentColor = colors.primaryText,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                badge()
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.align(Alignment.CenterVertically).semantics { heading() },
                        )
                        AccountStatusPill(statusText, statusStyle, Modifier.align(Alignment.CenterVertically))
                    }
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                    }
                }
            }
            supportingContent()
        }
    }
}
