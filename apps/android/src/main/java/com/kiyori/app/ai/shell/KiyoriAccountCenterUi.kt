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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.platform.accounts.kiyori.AccountView
import com.kiyori.ui.components.KiyoriHeroSummaryCard
import com.kiyori.ui.components.KiyoriOverviewCard
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import com.kiyori.ui.components.settings.KiyoriSettingsSection

/** Shared visual components for the account directory and provider detail heroes; owns no account state. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KiyoriAccountCompactIdentityCard(
    view: AccountView,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val signedIn = view.uid != null
    val displayName = view.nickname?.takeIf { signedIn && it.isNotBlank() }
        ?: stringResource(R.string.kiyori_account_title)
    KiyoriOverviewCard(
        title = displayName,
        modifier = modifier,
        onClick = onClick,
        leading = {
            if (signedIn) {
                val initial = displayName.trim().let { it.substring(0, it.offsetByCodePoints(0, 1)) }.uppercase()
                Box(Modifier.size(52.dp).clip(CircleShape).background(scheme.primary), contentAlignment = Alignment.Center) {
                    Text(initial, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = scheme.onPrimary)
                }
            } else {
                KiyoriSemanticIconBadge(
                    imageVector = Icons.Outlined.Shield,
                    tone = KiyoriSemanticTone.GREEN,
                    contentDescription = null,
                    containerSize = 48.dp,
                    iconSize = 26.dp,
                    toneIsAuthoritative = true,
                )
            }
        },
    ) {
        if (signedIn) {
            AccountStatusPill(stringResource(accountStatus(view.state)), accountStateBadgeStyle(view.state))
        } else if (view.exit != null && view.state != "signed_out") {
            AccountStatusPill(stringResource(R.string.kiyori_account_status_logout_pending), AccountBadgeStyle.WARNING)
            if (view.state != "logout_pending") {
                Text(
                    stringResource(accountStatus(view.state)),
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalKiyoriSettingsColors.current.secondaryText,
                )
            }
        } else {
            AccountStatusPill(
                stringResource(if (loading) R.string.kiyori_account_connection_status_loading else R.string.kiyori_account_status_signed_out),
                AccountBadgeStyle.NEUTRAL,
            )
            Text(
                stringResource(if (loading || view.configured) R.string.kiyori_account_summary else R.string.kiyori_account_unconfigured),
                style = MaterialTheme.typography.bodySmall,
                color = LocalKiyoriSettingsColors.current.secondaryText,
            )
        }
    }
}

@Composable
internal fun KiyoriAccountDirectoryGroup(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    KiyoriSettingsSection(
        title = title.ifBlank { null },
        modifier = modifier,
        content = content,
    )
}

@Composable
internal fun KiyoriAccountDirectoryDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 68.dp, end = 16.dp),
        color = kiyoriMistBackdropColors().rowDivider,
        thickness = KiyoriSurfaceTokens.outlineWidth,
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
    KiyoriSettingsGroupCard(
        modifier = modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.groupCard)
            .clickable(role = Role.Button, onClick = onClick),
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
    KiyoriHeroSummaryCard(
        title = title,
        subtitle = subtitle,
        leading = badge,
        status = { AccountStatusPill(statusText, statusStyle) },
        modifier = modifier,
        supportingContent = supportingContent,
    )
}
