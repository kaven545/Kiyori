package com.kiyori.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KIYORI_DRAWER_HEADER_HORIZONTAL_PADDING_DP
import com.kiyori.design.theme.KIYORI_DRAWER_HEADER_VERTICAL_PADDING_DP
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSemanticColors
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriUiTokens
import com.kiyori.design.theme.resolveColors

/** 只投影 App 的网络快照，三个抽屉不注册另一套网络监听。 */
data class KiyoriDrawerNetworkStatus(val isAvailable: Boolean, val type: String)
val LocalKiyoriDrawerNetworkStatus = staticCompositionLocalOf<KiyoriDrawerNetworkStatus> {
    error("Drawer network status requires the App provider")
}

private const val AI_DRAWER_QUICK_ACTION_HEIGHT_DP = 80
private const val AI_DRAWER_QUICK_ACTION_BADGE_RESERVED_HEIGHT_DP = 26
private const val AI_DRAWER_QUICK_ACTION_ICON_CONTAINER_SIZE_DP = 30
private const val AI_DRAWER_QUICK_ACTION_ICON_SIZE_DP = 18

@Composable
fun KiyoriDrawerStatusHeader(
    section: String,
    isNetworkAvailable: Boolean,
    networkType: String,
    actions: (@Composable () -> Unit)? = null,
) {
    val statusColors = KiyoriSemanticTone.CYAN.resolveColors()
    val statusColor = statusColors.icon
    val availabilityIndicatorColor =
        if (isNetworkAvailable) {
            KiyoriSemanticTone.GREEN.resolveColors().icon
        } else {
            KiyoriSemanticTone.RED.resolveColors().icon
        }
    Column(
        modifier = Modifier.fillMaxWidth().padding(
            horizontal = KIYORI_DRAWER_HEADER_HORIZONTAL_PADDING_DP.dp,
            vertical = KIYORI_DRAWER_HEADER_VERTICAL_PADDING_DP.dp,
        ),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            KiyoriDrawerTitle(Modifier.weight(1f), section = section)
            actions?.invoke()
        }
        Spacer(modifier = Modifier.height(10.dp))
        Surface(
            shape = CircleShape,
            color = statusColors.container,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Box(
                    modifier =
                        Modifier.size(6.dp)
                            .clip(CircleShape)
                            .background(availabilityIndicatorColor),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector =
                        if (isNetworkAvailable) Icons.Default.Wifi else Icons.Default.WifiOff,
                    contentDescription = stringResource(R.string.network_status_label),
                    tint = statusColor,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = networkType,
                    style = MaterialTheme.typography.labelMedium,
                    color = statusColor,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
fun KiyoriDrawerQuickAction(
    icon: ImageVector,
    tone: KiyoriSemanticTone,
    toneIsAuthoritative: Boolean = false,
    label: String,
    badgeText: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val mist = kiyoriMistBackdropColors()
    val colors = kiyoriResolvedFeatureIconColors(kiyoriIconColors(icon, tone, toneIsAuthoritative))
    val interactionSource = remember { MutableInteractionSource() }
    // 数字徽标也随系统字体放大；其保留区不能固定为普通字号的高度。
    val badgeReservedHeight = with(LocalDensity.current) {
        maxOf(AI_DRAWER_QUICK_ACTION_BADGE_RESERVED_HEIGHT_DP.dp,
            MaterialTheme.typography.labelSmall.lineHeight.toDp() + 10.dp)
    }
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier
            .semantics { this.selected = selected }
            .heightIn(min = AI_DRAWER_QUICK_ACTION_HEIGHT_DP.dp)
            .kiyoriPressScale(interactionSource, enabled = enabled),
        enabled = enabled,
        shape = KiyoriUiShapes.control,
        color =
            if (selected) {
                colors.container
            } else {
                mist.cardFill
            },
        border =
            BorderStroke(
                KiyoriSurfaceTokens.outlineWidth,
                if (selected) colors.icon.copy(alpha = 0.28f) else mist.cardHairline,
            ),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (badgeText.isNotBlank()) Surface(
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp),
                shape = CircleShape,
                color = colors.container,
            ) {
                Text(
                    text = badgeText,
                    style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                    color = colors.content,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
            // 为右上角状态徽标预留独立高度；否则“正常”等较宽文本会压在居中的图标上。
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            top = badgeReservedHeight,
                            start = 4.dp,
                            end = 4.dp,
                            bottom = 4.dp,
                        ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Top,
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = icon,
                    tone = tone,
                    contentDescription = null,
                    containerSize = AI_DRAWER_QUICK_ACTION_ICON_CONTAINER_SIZE_DP.dp,
                    iconSize = AI_DRAWER_QUICK_ACTION_ICON_SIZE_DP.dp,
                    toneIsAuthoritative = toneIsAuthoritative,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    // 三字入口在 2× 字号下允许换行，不能把“工作流”裁成“工作…”。
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun KiyoriDrawerNavigationRow(
    icon: ImageVector,
    tone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    toneIsAuthoritative: Boolean = false,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    label: String,
    onLongClick: (() -> Unit)? = null,
    colorsOverride: KiyoriSemanticColors? = null,
) {
    val mist = kiyoriMistBackdropColors()
    val colors = kiyoriResolvedFeatureIconColors(
        colors = colorsOverride ?: kiyoriIconColors(icon, tone, toneIsAuthoritative),
        preserveCustomColor = colorsOverride != null,
    )
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .semantics { this.selected = selected }
                .padding(horizontal = 12.dp, vertical = 2.dp)
                .heightIn(min = 48.dp)
                .kiyoriPressScale(interactionSource, enabled = enabled)
                .clip(KiyoriUiShapes.control)
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = ripple(),
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                    onLongClickLabel = if (onLongClick != null) "$label 的快捷访问设置" else null,
                    onLongClick = onLongClick,
                ),
        shape = KiyoriUiShapes.control,
        color =
            if (selected) {
                colors.container
            } else {
                mist.cardFill
            },
        border =
            BorderStroke(
                KiyoriSurfaceTokens.outlineWidth,
                if (selected) colors.icon.copy(alpha = 0.28f) else mist.cardHairline,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KiyoriSemanticIconBadge(
                imageVector = icon,
                tone = tone,
                contentDescription = null,
                containerSize = 30.dp,
                iconSize = 18.dp,
                toneIsAuthoritative = toneIsAuthoritative,
                colorsOverride = colorsOverride,
                preserveCustomColor = colorsOverride != null,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
