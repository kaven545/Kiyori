package com.kiyori.feature.anime

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.network.*
import com.kiyori.runtime.browser.browser.WebSessionBrowserSettingsStore
import com.kiyori.runtime.browser.browser.WebSessionSiteFeature
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.kiyoriIconColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 番剧模块对唯一网络代理所有者（KiyoriNetworkProxyManager）和浏览器站点直连策略的只读投影。 */
internal data class AnimeProxySnapshot(
    val enabled: Boolean = false,
    val mode: KiyoriNetworkConnectionMode = KiyoriNetworkConnectionMode.DIRECT,
    val externalActive: Boolean = false,
    val externalLabel: String = "DIRECT",
    val runtimePhase: KiyoriMihomoRuntimePhase = KiyoriMihomoRuntimePhase.STOPPED,
    val activeSubscriptionName: String? = null,
    val hasUsableSubscription: Boolean = false,
    val customRules: List<KiyoriNetworkProxyRule> = emptyList(),
    val browserDirectDomains: Set<String> = emptySet(),
) {
    val isRuleModeActive: Boolean
        get() = enabled && !externalActive && mode == KiyoriNetworkConnectionMode.RULE && hasUsableSubscription

    val isGlobalModeActive: Boolean
        get() = enabled && !externalActive &&
            (mode == KiyoriNetworkConnectionMode.GLOBAL || mode == KiyoriNetworkConnectionMode.PROXY) &&
            hasUsableSubscription

    val summaryLabel: String
        get() = when {
            externalActive && externalLabel == "SYSTEM_VPN_PROXY" -> "系统 VPN 与代理接管"
            externalActive && externalLabel == "SYSTEM_VPN" -> "系统 VPN 接管"
            externalActive -> "Android 系统代理接管"
            !enabled -> "内置代理未开启 · 直连"
            !hasUsableSubscription -> "内置代理待配置订阅"
            mode == KiyoriNetworkConnectionMode.RULE -> "内置代理 · 规则模式"
            mode == KiyoriNetworkConnectionMode.GLOBAL || mode == KiyoriNetworkConnectionMode.PROXY -> "内置代理 · 全局模式"
            else -> "内置代理 · 直连模式"
        }

    val chainDetail: String
        get() = when {
            externalActive -> "番剧源、内置浏览器、视频播放器与下载当前均跟随系统网络路由"
            isRuleModeActive -> "番剧源、内置浏览器、视频播放器与下载统一经 Mihomo 规则模式分流"
            isGlobalModeActive -> "番剧源、内置浏览器、视频播放器与下载统一经 Mihomo 全局代理"
            enabled -> "当前处于直连模式，番剧源与视频播放不经内嵌代理节点"
            else -> "番剧源、内置浏览器与视频播放器当前直连访问；可在设置开启规则模式"
        }
}

internal enum class AnimeHostProxyRouting(val label: String) {
    CUSTOM_PROXY("规则·走代理"),
    CUSTOM_DIRECT("规则·直连"),
    BROWSER_DIRECT("浏览器直连"),
    SUBSCRIPTION_RULE("规则分流"),
    GLOBAL_PROXY("全局代理"),
    DIRECT("直连"),
    SYSTEM_ROUTE("系统路由"),
}

internal fun resolveAnimeHostProxyRouting(
    rawHost: String,
    snapshot: AnimeProxySnapshot,
): AnimeHostProxyRouting {
    val host = rawHost.trim().lowercase().removeSuffix(".")
    if (host.isEmpty()) return AnimeHostProxyRouting.DIRECT
    if (snapshot.externalActive) return AnimeHostProxyRouting.SYSTEM_ROUTE
    if (snapshot.browserDirectDomains.any { domain ->
            val normalized = domain.trim().lowercase().removeSuffix(".")
            normalized.isNotEmpty() && (host == normalized || host.endsWith(".$normalized"))
        }
    ) {
        return AnimeHostProxyRouting.BROWSER_DIRECT
    }
    if (!snapshot.enabled || !snapshot.hasUsableSubscription || snapshot.mode == KiyoriNetworkConnectionMode.DIRECT) {
        return AnimeHostProxyRouting.DIRECT
    }
    if (snapshot.mode == KiyoriNetworkConnectionMode.GLOBAL || snapshot.mode == KiyoriNetworkConnectionMode.PROXY) {
        return AnimeHostProxyRouting.GLOBAL_PROXY
    }
    val matched = matchCustomRuleForHost(host, snapshot.customRules)
    return when (matched?.mode) {
        KiyoriNetworkRuleMode.PROXY -> AnimeHostProxyRouting.CUSTOM_PROXY
        KiyoriNetworkRuleMode.DIRECT -> AnimeHostProxyRouting.CUSTOM_DIRECT
        null -> AnimeHostProxyRouting.SUBSCRIPTION_RULE
    }
}

internal fun matchCustomRuleForHost(
    rawHost: String,
    rules: List<KiyoriNetworkProxyRule>,
): KiyoriNetworkProxyRule? {
    val host = rawHost.trim().lowercase().removeSuffix(".")
    if (host.isEmpty()) return null
    val enabled = rules.filter { it.enabled }
    return enabled.firstOrNull { rule ->
        val p = rule.pattern.trim().lowercase().removePrefix("*.").removePrefix(".").removeSuffix(".")
        when (rule.type) {
            KiyoriNetworkRuleType.DOMAIN -> p == host
            KiyoriNetworkRuleType.DOMAIN_SUFFIX -> p.isNotEmpty() && (host == p || host.endsWith(".$p"))
            KiyoriNetworkRuleType.DOMAIN_KEYWORD -> p.isNotEmpty() && host.contains(p)
            else -> false
        }
    }
}

internal fun animeRuleTargetDomain(rawHost: String): String {
    val host = rawHost.trim().lowercase().removeSuffix(".")
    if (host.isEmpty()) return ""
    return host.removePrefix("www.")
}

internal fun findDirectRuleForAnimeHost(
    rawHost: String,
    rules: List<KiyoriNetworkProxyRule>,
): KiyoriNetworkProxyRule? {
    val domain = animeRuleTargetDomain(rawHost)
    val host = rawHost.trim().lowercase().removeSuffix(".")
    if (domain.isEmpty()) return null
    return rules.firstOrNull { rule ->
        val p = rule.pattern.trim().lowercase().removePrefix("*.").removePrefix(".").removeSuffix(".")
        rule.type in setOf(KiyoriNetworkRuleType.DOMAIN, KiyoriNetworkRuleType.DOMAIN_SUFFIX) &&
            (p == domain || p == host)
    }
}

/**
 * 写入唯一网络代理所有者（KiyoriNetworkProxyManager）的自定义规则。
 * 规则模式下自定义规则优先于订阅规则，一次修改同步作用于番剧源、内置浏览器、播放器与下载。
 */
internal suspend fun applyAnimeHostProxyRule(
    context: Context,
    rawHost: String,
    targetMode: KiyoriNetworkRuleMode?,
): String {
    val domain = animeRuleTargetDomain(rawHost)
    require(domain.isNotBlank()) { "无效的来源域名" }
    val manager = KiyoriNetworkProxyManager.getInstance(context)
    val currentConfig = (manager.configState.value as? KiyoriNetworkProxyStoreState.Ready)?.config
        ?: error("代理配置尚未就绪")
    val existing = findDirectRuleForAnimeHost(rawHost, currentConfig.customRules)
    return if (targetMode == null) {
        if (existing != null) {
            manager.removeCustomRule(existing.id)
            "已恢复 $domain 跟随订阅规则"
        } else {
            "$domain 当前已跟随订阅规则"
        }
    } else {
        val label = if (targetMode == KiyoriNetworkRuleMode.PROXY) "走代理" else "直连"
        if (existing != null) {
            manager.updateCustomRule(existing.id, existing.pattern, existing.type, targetMode, enabled = true)
        } else {
            manager.addCustomRule(domain, KiyoriNetworkRuleType.DOMAIN_SUFFIX, targetMode)
        }
        "已将 $domain 设为规则模式「$label」（番剧源/浏览器/播放器同步生效）"
    }
}

@Composable
internal fun rememberAnimeProxySnapshot(offlinePreview: Boolean = false): AnimeProxySnapshot {
    if (offlinePreview) return AnimeProxySnapshot()
    val context = LocalContext.current
    val manager = remember(context) {
        runCatching { KiyoriNetworkProxyManager.getInstance(context) }.getOrNull()
    } ?: return AnimeProxySnapshot()
    val browserSettingsStore = remember(context) {
        runCatching { WebSessionBrowserSettingsStore.getInstance(context) }.getOrNull()
    }
    val configState by manager.configState.collectAsState()
    val runtimeState by manager.runtimeState.collectAsState()
    val externalRoute by manager.externalNetworkRouteState.collectAsState()
    val browserState = browserSettingsStore?.state?.collectAsState()?.value
    val config = (configState as? KiyoriNetworkProxyStoreState.Ready)?.config
    val activeSub = config?.let(KiyoriNetworkProxyPolicy::activeSubscription)
    val browserDirectDomains = remember(browserState) {
        browserState?.siteSettingsRules
            ?.filter { WebSessionSiteFeature.DISABLE_NETWORK_PROXY in it.disabledFeatures }
            ?.mapTo(linkedSetOf()) { it.domain }
            .orEmpty()
    }
    return AnimeProxySnapshot(
        enabled = config?.enabled == true,
        mode = config?.defaultMode ?: KiyoriNetworkConnectionMode.DIRECT,
        externalActive = externalRoute.isActiveForApp,
        externalLabel = externalRoute.routeLabel,
        runtimePhase = runtimeState.phase,
        activeSubscriptionName = activeSub?.displayName,
        hasUsableSubscription = config != null && KiyoriNetworkProxyPolicy.canEnable(config),
        customRules = config?.customRules.orEmpty(),
        browserDirectDomains = browserDirectDomains,
    )
}

@Composable
internal fun AnimeProxyStatusStrip(
    snapshot: AnimeProxySnapshot,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = snapshot.isRuleModeActive || snapshot.isGlobalModeActive || snapshot.externalActive
    val containerColor = when {
        snapshot.isRuleModeActive -> MaterialTheme.colorScheme.primaryContainer
        snapshot.isGlobalModeActive -> MaterialTheme.colorScheme.secondaryContainer
        snapshot.externalActive -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val contentColor = when {
        snapshot.isRuleModeActive -> MaterialTheme.colorScheme.onPrimaryContainer
        snapshot.isGlobalModeActive -> MaterialTheme.colorScheme.onSecondaryContainer
        snapshot.externalActive -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = containerColor,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                if (active) Icons.Outlined.VpnKey else Icons.Outlined.Public,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = contentColor,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    snapshot.summaryLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    snapshot.activeSubscriptionName?.takeIf { snapshot.enabled && !snapshot.externalActive }
                        ?.let { "订阅：$it · 番剧源/浏览器/播放器共用链路" }
                        ?: snapshot.chainDetail,
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                Icons.Outlined.Tune,
                contentDescription = "网络代理联动",
                modifier = Modifier.size(18.dp),
                tint = contentColor,
            )
        }
    }
}

@Composable
internal fun AnimeHostProxyBadge(
    routing: AnimeHostProxyRouting,
    modifier: Modifier = Modifier,
) {
    if (routing == AnimeHostProxyRouting.DIRECT || routing == AnimeHostProxyRouting.SUBSCRIPTION_RULE) return
    val (bg, fg) = when (routing) {
        AnimeHostProxyRouting.CUSTOM_PROXY, AnimeHostProxyRouting.GLOBAL_PROXY ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        AnimeHostProxyRouting.CUSTOM_DIRECT, AnimeHostProxyRouting.BROWSER_DIRECT ->
            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        AnimeHostProxyRouting.SYSTEM_ROUTE ->
            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        AnimeHostProxyRouting.DIRECT, AnimeHostProxyRouting.SUBSCRIPTION_RULE ->
            MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(modifier = modifier, shape = KiyoriUiShapes.extraSmall, color = bg) {
        Text(
            routing.label,
            Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
internal fun AnimeProxyOverviewDialog(
    snapshot: AnimeProxySnapshot,
    onDismiss: () -> Unit,
    onOpenSettings: (() -> Unit)?,
    onNotice: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun switchMode(targetMode: KiyoriNetworkConnectionMode) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                KiyoriNetworkProxyManager.getInstance(context).updateConfig { current ->
                    current.copy(defaultMode = targetMode)
                }
                val label = when (targetMode) {
                    KiyoriNetworkConnectionMode.RULE -> "规则模式"
                    KiyoriNetworkConnectionMode.GLOBAL, KiyoriNetworkConnectionMode.PROXY -> "全局模式"
                    KiyoriNetworkConnectionMode.DIRECT -> "直连模式"
                }
                onNotice("已切换至$label（番剧源、浏览器与播放器立即生效）")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "切换代理模式失败"
            } finally {
                busy = false
            }
        }
    }

    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("番剧网络与代理链路") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(snapshot.summaryLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(snapshot.chainDetail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (snapshot.activeSubscriptionName != null) {
                            Text(
                                "当前订阅：${snapshot.activeSubscriptionName} · 自定义规则 ${snapshot.customRules.count { it.enabled }} 条",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                Text(
                    "统一链路说明：\n• 番剧源检索/选集/探针：共用浏览器代理策略与 Cookie\n• 内置浏览器打开官网/验证页：经 WebView ProxyController\n• 视频播放器：经主进程动态桥接，HLS 分片与重定向实时命中规则模式",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (snapshot.enabled && snapshot.hasUsableSubscription && !snapshot.externalActive) {
                    Text("快捷切换路由模式", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(
                            KiyoriNetworkConnectionMode.RULE to "规则模式",
                            KiyoriNetworkConnectionMode.GLOBAL to "全局模式",
                            KiyoriNetworkConnectionMode.DIRECT to "直连模式",
                        ).forEach { (mode, label) ->
                            val selected = snapshot.mode == mode ||
                                (mode == KiyoriNetworkConnectionMode.GLOBAL && snapshot.mode == KiyoriNetworkConnectionMode.PROXY)
                            com.kiyori.ui.components.KiyoriCapsuleChip(
                                label = label,
                                selected = selected,
                                onClick = { if (!selected) switchMode(mode) },
                                enabled = !busy,
                                compact = true,
                            )
                        }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (onOpenSettings != null) {
                TextButton(onClick = { onDismiss(); onOpenSettings() }) { Text("前往网络代理设置") }
            } else {
                TextButton(onClick = onDismiss) { Text("知道了") }
            }
        },
        dismissButton = {
            if (onOpenSettings != null) TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}
