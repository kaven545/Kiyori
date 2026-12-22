package com.kiyori.app.ai.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.platform.accounts.kiyori.AccountView
import com.kiyori.ui.components.KiyoriSemanticIconBadge

/** Shared visual components for account directory cards and provider detail heroes; owns no account state. */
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
                ?: view.username
                ?: stringResource(R.string.kiyori_account_title)
            val initial = displayName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "K"
            Row(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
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
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    view.username?.let { username ->
                        Text(
                            text = "@$username",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AccountStatusPill(
                            text = stringResource(accountStatus(view.state)),
                            style = accountStateBadgeStyle(view.state),
                        )
                        view.plan?.let { plan ->
                            AccountStatusPill(text = plan, style = AccountBadgeStyle.BRAND)
                        }
                        Surface(
                            shape = KiyoriUiShapes.small,
                            color = colors.pageBackground,
                            contentColor = colors.secondaryText,
                        ) {
                            Text(
                                text = stringResource(R.string.kiyori_account_uid, view.uid.orEmpty()),
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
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
                modifier = Modifier.fillMaxWidth().padding(20.dp),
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
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.kiyori_account_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    if (loading) {
                        AccountStatusPill(
                            text = stringResource(R.string.kiyori_account_connection_status_loading),
                            style = AccountBadgeStyle.NEUTRAL,
                        )
                    } else {
                        AccountStatusPill(
                            text = stringResource(R.string.kiyori_account_status_signed_out),
                            style = AccountBadgeStyle.NEUTRAL,
                        )
                    }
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

@OptIn(ExperimentalLayoutApi::class)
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
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = icon,
                tone = iconTone,
                contentDescription = null,
                containerSize = 40.dp,
                iconSize = 22.dp,
                toneIsAuthoritative = true,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    AccountStatusPill(text = statusText, style = statusStyle)
                }
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
            }
            Spacer(Modifier.width(2.dp))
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
    val colors = LocalKiyoriSettingsColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = colors.cardBackground,
        contentColor = colors.primaryText,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = icon,
                    tone = iconTone,
                    contentDescription = null,
                    containerSize = 48.dp,
                    iconSize = 26.dp,
                    toneIsAuthoritative = true,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                    }
                }
            }
            AccountStatusPill(text = statusText, style = statusStyle)
            supportingContent()
        }
    }
}
