package com.kiyori.app.ai.shell

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriSegmentedPill
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.network.KiyoriNetworkConnectionMode
import com.kiyori.platform.network.KiyoriNetworkProxyRule
import com.kiyori.platform.network.KiyoriNetworkRuleMode
import com.kiyori.platform.network.KiyoriNetworkRuleType
import com.kiyori.platform.network.KiyoriProxySubscription
import com.kiyori.platform.network.MihomoNodeTestResult
import com.kiyori.platform.network.MihomoNodeTestStatus
import com.kiyori.platform.network.MihomoProxyGroupSummary
import com.kiyori.platform.network.isKiyoriNetworkRulePatternValid
import java.util.Locale

@Composable
internal fun NetworkProxyNodeCard(
    node: MihomoNodeTestResult,
    selected: Boolean,
    selectable: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    onTest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    val latencyTone =
        when (node.status) {
            MihomoNodeTestStatus.SUCCESS -> {
                val ms = node.delayMillis
                when {
                    ms == null -> KiyoriSemanticTone.GREEN
                    ms < 150 -> KiyoriSemanticTone.GREEN
                    ms < 400 -> KiyoriSemanticTone.ORANGE
                    else -> KiyoriSemanticTone.RED
                }
            }
            MihomoNodeTestStatus.TIMEOUT,
            MihomoNodeTestStatus.FAILED,
            -> KiyoriSemanticTone.RED
            MihomoNodeTestStatus.UNTESTED -> null
        }
    val latencyColors = latencyTone?.resolveColors()
    val mistColors = kiyoriMistBackdropColors()
    Surface(
        modifier = modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.42f),
        shape = KiyoriUiShapes.groupCard,
        color = if (selected) colors.accent.copy(alpha = 0.10f) else mistColors.cardFill,
        border = BorderStroke(
            width = KiyoriSurfaceTokens.outlineWidth,
            color = if (selected) colors.accent.copy(alpha = 0.55f) else mistColors.cardHairline,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .semantics { this.selected = selected }
                .clickable(enabled = enabled && selectable, role = Role.Button) { onSelect() }
                .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "已选择节点",
                    tint = colors.accent,
                    modifier = Modifier.size(19.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = node.name,
                    color = if (selected) colors.accent else colors.primaryText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        append(node.type)
                        if (!selectable) append(" · 自动策略组由 Mihomo 决定")
                    },
                    color = colors.secondaryText,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                shape = KiyoriUiShapes.small,
                color = latencyColors?.container ?: mistColors.pillFill,
            ) {
                Text(
                    text = nodeDelayLabel(node),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    color = latencyColors?.icon ?: colors.secondaryText,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
            IconButton(enabled = enabled, onClick = onTest, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.Speed, contentDescription = "测速 ${node.name}", tint = colors.accent, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
internal fun NetworkProxySubscriptionRow(
    subscription: KiyoriProxySubscription,
    active: Boolean,
    enabled: Boolean,
    menuExpanded: Boolean,
    onSelect: () -> Unit,
    onOpenMenu: () -> Unit,
    onDismissMenu: () -> Unit,
    onUpdate: () -> Unit,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val mistColors = kiyoriMistBackdropColors()
    val activeColors = KiyoriSemanticTone.GREEN.resolveColors()
    val usage = subscription.usage
    val usedBytes =
        if (usage?.downloadBytes != null && usage.uploadBytes != null) {
            (usage.downloadBytes + usage.uploadBytes).coerceAtLeast(0L)
        } else {
            null
        }
    val totalBytes = usage?.totalBytes?.takeIf { it > 0L }
    val usageFraction =
        if (usedBytes != null && totalBytes != null) {
            (usedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            null
        }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .alpha(if (enabled) 1f else 0.42f)
            .clickable(enabled = enabled, onClick = onSelect)
            .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = subscription.displayName,
                    color = colors.primaryText,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (active) {
                    Surface(shape = KiyoriUiShapes.small, color = activeColors.container) {
                        Text(
                            "使用中",
                            color = activeColors.icon,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(
                text = subscriptionListDescription(subscription),
                color = colors.secondaryText,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (usageFraction != null && usedBytes != null && totalBytes != null) {
                LinearProgressIndicator(
                    progress = { usageFraction },
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp).height(4.dp).clip(KiyoriUiShapes.pill),
                    color = if (usageFraction > 0.85f) MaterialTheme.colorScheme.error else colors.accent,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
            }
        }
        Box {
            IconButton(enabled = enabled, onClick = onOpenMenu, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.MoreVert, contentDescription = "管理 ${subscription.displayName}", tint = colors.mutedIcon)
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = onDismissMenu,
                shape = KiyoriUiShapes.card,
                containerColor = mistColors.sheetFill,
            ) {
                DropdownMenuItem(
                    text = { Text("更新订阅") },
                    leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                    onClick = onUpdate,
                )
                DropdownMenuItem(
                    text = { Text("编辑") },
                    leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                    onClick = onEdit,
                )
                DropdownMenuItem(
                    text = { Text("创建副本") },
                    leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                    onClick = onCopy,
                )
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                    leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                    onClick = onDelete,
                )
            }
        }
    }
}

internal fun isCustomRuleInputValid(
    raw: String,
    type: KiyoriNetworkRuleType,
): Boolean = isKiyoriNetworkRulePatternValid(raw, type)

internal val customRuleEditorTypes =
    KiyoriNetworkRuleType.entries.filterNot { type ->
        type in setOf(
            KiyoriNetworkRuleType.GEOSITE,
            KiyoriNetworkRuleType.IP_ASN,
            KiyoriNetworkRuleType.GEOIP,
            KiyoriNetworkRuleType.SRC_GEOIP,
            KiyoriNetworkRuleType.SRC_IP_ASN,
            KiyoriNetworkRuleType.RULE_SET,
            KiyoriNetworkRuleType.SUB_RULE,
            KiyoriNetworkRuleType.MATCH,
        )
    }

internal fun customRuleTypeLabel(type: KiyoriNetworkRuleType): String =
    when (type) {
        KiyoriNetworkRuleType.DOMAIN -> "完整域名 · DOMAIN"
        KiyoriNetworkRuleType.DOMAIN_SUFFIX -> "域名后缀 · DOMAIN-SUFFIX"
        KiyoriNetworkRuleType.DOMAIN_KEYWORD -> "域名关键字 · DOMAIN-KEYWORD"
        KiyoriNetworkRuleType.IP_CIDR -> "IPv4 网段 · IP-CIDR"
        KiyoriNetworkRuleType.IP_CIDR6 -> "IPv6 网段 · IP-CIDR6"
        KiyoriNetworkRuleType.GEOIP -> "IP 国家/地区 · GEOIP"
        else -> type.wireName
    }

internal fun customRuleTypeDescription(type: KiyoriNetworkRuleType): String =
    when (type) {
        KiyoriNetworkRuleType.DOMAIN -> "仅匹配这个完整域名"
        KiyoriNetworkRuleType.DOMAIN_SUFFIX -> "匹配该域名及其所有子域名"
        KiyoriNetworkRuleType.DOMAIN_KEYWORD -> "域名中包含此关键字时命中"
        KiyoriNetworkRuleType.IP_CIDR,
        KiyoriNetworkRuleType.IP_CIDR6,
        KiyoriNetworkRuleType.SRC_IP_CIDR,
        -> "使用 CIDR 表示法，例如 203.0.113.0/24"
        KiyoriNetworkRuleType.GEOIP,
        KiyoriNetworkRuleType.SRC_GEOIP,
        -> "使用国家或地区代码，例如 CN"
        else -> "填写 ${type.wireName} 的 Mihomo 匹配内容"
    }

internal fun customRulePatternExample(type: KiyoriNetworkRuleType): String =
    when (type) {
        KiyoriNetworkRuleType.DOMAIN,
        KiyoriNetworkRuleType.DOMAIN_SUFFIX,
        -> "例如 example.com"
        KiyoriNetworkRuleType.DOMAIN_KEYWORD -> "例如 bilibili"
        KiyoriNetworkRuleType.IP_CIDR -> "例如 203.0.113.0/24"
        KiyoriNetworkRuleType.IP_CIDR6 -> "例如 2001:db8::/32"
        KiyoriNetworkRuleType.GEOIP,
        KiyoriNetworkRuleType.SRC_GEOIP,
        -> "例如 CN"
        else -> "输入匹配内容"
    }

internal fun filteredCustomRules(
    rules: List<KiyoriNetworkProxyRule>,
    rawQuery: String,
): List<KiyoriNetworkProxyRule> {
    val query = rawQuery.trim().lowercase(Locale.ROOT)
    if (query.isBlank()) return rules
    return rules.filter { rule ->
        rule.pattern.lowercase(Locale.ROOT).contains(query) ||
            rule.type.wireName.lowercase(Locale.ROOT).contains(query) ||
            rule.mode.name.lowercase(Locale.ROOT).contains(query) ||
            customRuleTypeLabel(rule.type).lowercase(Locale.ROOT).contains(query)
    }
}

internal fun filteredSubscriptionRules(
    rules: List<String>,
    rawQuery: String,
): List<IndexedValue<String>> {
    val query = rawQuery.trim().lowercase(Locale.ROOT)
    return rules.withIndex().filter { indexed ->
        query.isBlank() || indexed.value.lowercase(Locale.ROOT).contains(query)
    }
}

@Composable
internal fun CustomRuleRow(
    rule: KiyoriNetworkProxyRule,
    enabled: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggle: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val modeTone = when (rule.mode) {
        KiyoriNetworkRuleMode.DIRECT -> KiyoriSemanticTone.GREEN
        KiyoriNetworkRuleMode.PROXY -> KiyoriSemanticTone.CYAN
    }
    val modeColors = modeTone.resolveColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .alpha(if (enabled) 1f else 0.42f)
            .clickable(enabled = enabled, onClick = onEdit)
            .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = rule.pattern,
                color = colors.primaryText,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(shape = KiyoriUiShapes.small, color = modeColors.container) {
                    Text(
                        text = when (rule.mode) {
                            KiyoriNetworkRuleMode.DIRECT -> "直连"
                            KiyoriNetworkRuleMode.PROXY -> "代理"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = modeColors.icon,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
                Text(
                    text = customRuleTypeLabel(rule.type),
                    color = colors.secondaryText,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Switch(checked = rule.enabled, onCheckedChange = { onToggle() }, enabled = enabled)
        IconButton(enabled = enabled, onClick = onDelete, modifier = Modifier.size(48.dp)) {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = "删除规则 ${rule.pattern}",
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
internal fun SubscriptionRuleRow(
    rule: String,
    enabled: Boolean,
    onEdit: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val mistColors = kiyoriMistBackdropColors()
    val kind = rule.substringBefore(',').trim().ifBlank { "未知类型" }
    val target = rule.substringAfterLast(',').trim().ifBlank { "未知目标" }
    val targetTone = when (target.uppercase(Locale.ROOT)) {
        "DIRECT" -> KiyoriSemanticTone.GREEN
        "REJECT", "REJECT-DROP" -> KiyoriSemanticTone.RED
        else -> KiyoriSemanticTone.BLUE
    }
    val targetColors = targetTone.resolveColors()
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .alpha(if (enabled) 1f else 0.42f)
                .clickable(enabled = enabled, onClick = onEdit)
                .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = rule,
            color = colors.primaryText,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            softWrap = true,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(shape = KiyoriUiShapes.small, color = mistColors.pillFill) {
                Text(
                    text = kind,
                    color = colors.secondaryText,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            Surface(shape = KiyoriUiShapes.small, color = targetColors.container) {
                Text(
                    text = target,
                    color = targetColors.icon,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = "点击编辑",
                color = colors.secondaryText,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
internal fun NetworkProxyGroupTabs(
    groups: List<MihomoProxyGroupSummary>,
    selectedGroupName: String?,
    enabled: Boolean,
    onSelect: (MihomoProxyGroupSummary) -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            groups.forEach { group ->
                val selected = group.name == selectedGroupName
                FilterChip(
                    selected = selected,
                    enabled = enabled,
                    onClick = { onSelect(group) },
                    shape = KiyoriUiShapes.pill,
                    label = {
                        Text(
                            text = groupDisplayName(group.name),
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colors.accent.copy(alpha = 0.14f),
                        selectedLabelColor = colors.accent,
                    ),
                )
            }
        }
        HorizontalDivider(color = colors.divider, thickness = 0.6.dp)
    }
}

@Composable
internal fun NetworkProxySegmentedMode(
    selected: KiyoriNetworkConnectionMode,
    enabled: Boolean,
    onSelect: (KiyoriNetworkConnectionMode) -> Unit,
) {
    // PROXY is the legacy persisted name for global mode.
    KiyoriSegmentedPill(
        segments = listOf(
            KiyoriNetworkConnectionMode.RULE to "规则",
            KiyoriNetworkConnectionMode.GLOBAL to "全局",
            KiyoriNetworkConnectionMode.DIRECT to "直连",
        ),
        selected = if (selected == KiyoriNetworkConnectionMode.PROXY) KiyoriNetworkConnectionMode.GLOBAL else selected,
        enabled = enabled,
        onSelect = onSelect,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
    )
}
