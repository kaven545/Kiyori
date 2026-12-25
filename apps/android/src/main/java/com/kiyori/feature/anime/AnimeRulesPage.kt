package com.kiyori.feature.anime

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.network.KiyoriNetworkRuleMode
import com.kiyori.ui.components.kiyoriIconColor

/** 根栏目陈列全部番剧源，提供直达内置浏览器官网入口、规则模式状态联动与快捷更新。 */
@Composable
internal fun AnimeRulesPage(
    state: AnimeLibraryState,
    onOpen: (AnimeRule) -> Unit,
    onManage: () -> Unit,
    onOpenWebsite: (AnimeRule) -> Unit = {},
    onQuickUpdate: (() -> Unit)? = null,
    proxySnapshot: AnimeProxySnapshot = AnimeProxySnapshot(),
    onOpenProxyDialog: () -> Unit = {},
    onSetHostProxy: ((String, KiyoriNetworkRuleMode?) -> Unit)? = null,
    verifiedSources: Set<String> = emptySet(),
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("全部") }
    val deprecatedCount = remember(state.rules) { state.rules.count { it.isDeprecated } }
    val enabledCount = remember(state.rules, state.disabled) { state.rules.count { it.key !in state.disabled } }
    val filterOptions = remember(deprecatedCount) {
        if (deprecatedCount > 0) listOf("全部", "已启用", "已停用", "已失效")
        else listOf("全部", "已启用", "已停用")
    }
    LaunchedEffect(filterOptions) {
        if (filter !in filterOptions) filter = "全部"
    }
    val rules = state.rules.filter {
        (it.name.contains(query, true) || it.base.contains(query, true)) &&
            when (filter) {
                "已启用" -> it.key !in state.disabled
                "已停用" -> it.key in state.disabled
                "已失效" -> it.isDeprecated
                else -> true
            }
    }
    Column(Modifier.fillMaxSize()) {
        AnimeProxyStatusStrip(
            snapshot = proxySnapshot,
            onClick = onOpenProxyDialog,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                buildString {
                    append("${state.rules.size} 个来源 · $enabledCount 已启用")
                    if (deprecatedCount > 0) append(" · $deprecatedCount 已失效")
                },
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (onQuickUpdate != null) {
                TextButton(onQuickUpdate, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                    Icon(Icons.Outlined.SystemUpdateAlt, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("更新")
                }
            }
            TextButton(onManage, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("管理")
            }
        }
        AnimeSearchBox(query, { query = it }, "查找来源名称或网址", Modifier.padding(horizontal = 12.dp))
        AnimeFilterStrip(filterOptions, filter) { filter = it }
        val bottomClearance = com.kiyori.ui.components.LocalKiyoriFloatingBottomBarClearance.current
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 12.dp + bottomClearance),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!state.loading && rules.isEmpty()) {
                item { AnimeMessage(if (query.isBlank()) "暂无来源" else "没有匹配的来源") }
            }
            items(rules, key = { it.key }) { rule ->
                val isDisabled = rule.key in state.disabled
                val isVerified = rule.key in verifiedSources
                val host = rule.host
                val hostRouting = resolveAnimeHostProxyRouting(host, proxySnapshot)
                var proxyMenu by remember { mutableStateOf(false) }
                Surface(
                    onClick = { onOpen(rule) },
                    shape = KiyoriUiShapes.card,
                    color = if (isDisabled) MaterialTheme.colorScheme.surfaceContainerLowest
                    else MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = KiyoriUiShapes.small,
                            color = when {
                                rule.isDeprecated -> MaterialTheme.colorScheme.errorContainer
                                isVerified -> MaterialTheme.colorScheme.primaryContainer
                                isDisabled -> MaterialTheme.colorScheme.surfaceContainerHigh
                                else -> MaterialTheme.colorScheme.secondaryContainer
                            },
                        ) {
                            Icon(
                                when {
                                    rule.isDeprecated -> Icons.Outlined.WarningAmber
                                    isVerified -> Icons.Outlined.CheckCircleOutline
                                    else -> Icons.Outlined.Extension
                                },
                                contentDescription = null,
                                modifier = Modifier.padding(8.dp).size(20.dp),
                                tint = when {
                                    rule.isDeprecated -> MaterialTheme.colorScheme.onErrorContainer
                                    isVerified -> MaterialTheme.colorScheme.onPrimaryContainer
                                    isDisabled -> MaterialTheme.colorScheme.onSurfaceVariant
                                    else -> kiyoriIconColor(Icons.Outlined.Extension)
                                },
                            )
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    rule.name,
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (isDisabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (rule.version.isNotBlank()) {
                                    Text(
                                        "v${rule.version}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (rule.isDeprecated) {
                                    Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.errorContainer) {
                                        Text(
                                            "已失效",
                                            Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                        )
                                    }
                                } else if (isDisabled) {
                                    Text("已停用", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    host.ifBlank { rule.base },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (rule.searchMode == "api" || rule.chapterMode == "api") {
                                    Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                        Text(
                                            "API ${rule.apiVersion}",
                                            Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                if (rule.adBlocker) {
                                    Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                        Text(
                                            "去广告",
                                            Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                if (rule.antiCrawlerEnabled) {
                                    Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.tertiaryContainer) {
                                        Text(
                                            "需验证",
                                            Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        )
                                    }
                                }
                                AnimeHostProxyBadge(hostRouting)
                            }
                        }
                        if (proxySnapshot.isRuleModeActive && host.isNotBlank() && onSetHostProxy != null) {
                            Box {
                                IconButton(
                                    onClick = { proxyMenu = true },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Outlined.AltRoute,
                                        contentDescription = "配置${rule.name}代理规则",
                                        modifier = Modifier.size(19.dp),
                                        tint = if (hostRouting == AnimeHostProxyRouting.CUSTOM_PROXY || hostRouting == AnimeHostProxyRouting.CUSTOM_DIRECT)
                                            MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                DropdownMenu(proxyMenu, { proxyMenu = false }) {
                                    DropdownMenuItem(
                                        text = { Text("规则模式：强制走代理") },
                                        onClick = { proxyMenu = false; onSetHostProxy(host, KiyoriNetworkRuleMode.PROXY) },
                                        trailingIcon = { if (hostRouting == AnimeHostProxyRouting.CUSTOM_PROXY) Icon(Icons.Outlined.Check, null) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("规则模式：强制直连") },
                                        onClick = { proxyMenu = false; onSetHostProxy(host, KiyoriNetworkRuleMode.DIRECT) },
                                        trailingIcon = { if (hostRouting == AnimeHostProxyRouting.CUSTOM_DIRECT) Icon(Icons.Outlined.Check, null) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("规则模式：跟随订阅规则") },
                                        onClick = { proxyMenu = false; onSetHostProxy(host, null) },
                                        trailingIcon = { if (hostRouting == AnimeHostProxyRouting.SUBSCRIPTION_RULE) Icon(Icons.Outlined.Check, null) },
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = { onOpenWebsite(rule) },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Language,
                                contentDescription = "打开${rule.name}官网",
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Icon(
                            Icons.Outlined.ChevronRight,
                            contentDescription = null,
                            modifier = Modifier.padding(end = 6.dp).size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
