package com.kiyori.feature.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.runtime.browser.browser.BrowserAdBlockState
import com.kiyori.runtime.browser.browser.WebSessionBrowserSettings
import com.kiyori.runtime.browser.browser.WebSessionSiteFeature
import com.kiyori.runtime.browser.browser.browserProxyResourceDomains
import com.kiyori.runtime.browser.browser.resolveBrowserAdBlockAllowlistedDomain
import com.kiyori.runtime.browser.browser.resolveWebSessionNetworkProxyDisabledDomain
import com.kiyori.runtime.browser.browser.siteSettingsRule
import com.kiyori.ui.common.icons.KiyoriActionIcons
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriInlineNotice
import com.kiyori.ui.components.KiyoriStatusChip
import com.kiyori.ui.components.KiyoriSwitch

internal enum class WebSessionSiteSettingId {
    NETWORK_PROXY,
    AD_BLOCKING,
    USER_SCRIPTS,
    RETURN_WITHOUT_RELOAD,
    SWIPE_HISTORY_NAVIGATION,
    FORCE_PAGE_ZOOM,
    WEB_ELEMENT_LONG_PRESS_MENU,
    WEB_PAGE_OPEN_APP,
    WEB_PAGE_GEOLOCATION,
    WEBSITE_PASSWORD_SAVING,
    MEDIA_CANDIDATE_BADGE,
    AUTOMATIC_FLOATING_PLAYBACK,
}

internal data class WebSessionSiteSettingSpec(
    val id: WebSessionSiteSettingId,
    val title: String,
    val description: String,
    val feature: WebSessionSiteFeature?,
)

internal data class WebSessionSiteSettingSection(
    val title: String,
    val description: String,
    val settings: List<WebSessionSiteSettingSpec>,
)

internal val webSessionSiteSettingSections =
    listOf(
        WebSessionSiteSettingSection(
            title = "网络",
            description = "控制当前域名是否经过 Kiyori 应用内代理",
            settings =
                listOf(
                    WebSessionSiteSettingSpec(
                        id = WebSessionSiteSettingId.NETWORK_PROXY,
                        title = "禁用网络代理",
                        description = "当前域名及其子域名绕过应用代理；跨域资源须在下方另设，系统 VPN/代理仍生效",
                        feature = WebSessionSiteFeature.DISABLE_NETWORK_PROXY,
                    ),
                ),
        ),
        WebSessionSiteSettingSection(
            title = "内容与脚本",
            description = "控制当前域名的内容过滤和网页脚本运行",
            settings =
                listOf(
                    WebSessionSiteSettingSpec(
                        id = WebSessionSiteSettingId.AD_BLOCKING,
                        title = "禁用广告拦截",
                        description = "不再对当前域名应用网络过滤和元素隐藏规则",
                        feature = null,
                    ),
                    WebSessionSiteSettingSpec(
                        id = WebSessionSiteSettingId.USER_SCRIPTS,
                        title = "禁用用户脚本",
                        description = "阻止脚本注入、菜单命令、桥接能力和脚本网络规则",
                        feature = WebSessionSiteFeature.USER_SCRIPTS,
                    ),
                ),
        ),
        WebSessionSiteSettingSection(
            title = "页面与交互",
            description = "限制当前域名的页面返回、缩放和元素操作能力",
            settings =
                listOf(
                    WebSessionSiteSettingSpec(
                        id = WebSessionSiteSettingId.RETURN_WITHOUT_RELOAD,
                        title = "禁用返回不重载",
                        description = "返回此域名页面时不再强制使用历史缓存",
                        feature = WebSessionSiteFeature.RETURN_WITHOUT_RELOAD,
                    ),
                    WebSessionSiteSettingSpec(
                        id = WebSessionSiteSettingId.SWIPE_HISTORY_NAVIGATION,
                        title = "禁用左右滑动前进后退",
                        description = "避免当前域名的横向轮播和画布手势触发浏览器导航",
                        feature = WebSessionSiteFeature.SWIPE_HISTORY_NAVIGATION,
                    ),
                    WebSessionSiteSettingSpec(
                        id = WebSessionSiteSettingId.FORCE_PAGE_ZOOM,
                        title = "禁用强制页面缩放",
                        description = "遵从当前域名网页自身声明的缩放限制",
                        feature = WebSessionSiteFeature.FORCE_PAGE_ZOOM,
                    ),
                    WebSessionSiteSettingSpec(
                        id = WebSessionSiteSettingId.WEB_ELEMENT_LONG_PRESS_MENU,
                        title = "禁用网页元素长按菜单",
                        description = "不在当前域名显示 Kiyori 的链接、图片和元素操作菜单",
                        feature = WebSessionSiteFeature.WEB_ELEMENT_LONG_PRESS_MENU,
                    ),
                ),
        ),
        WebSessionSiteSettingSection(
            title = "权限与隐私",
            description = "收紧当前域名可使用的外部能力和本地凭据能力",
            settings =
                listOf(
                    WebSessionSiteSettingSpec(
                        id = WebSessionSiteSettingId.WEB_PAGE_OPEN_APP,
                        title = "禁止网页打开应用",
                        description = "阻止当前域名通过外部链接唤起已安装应用",
                        feature = WebSessionSiteFeature.WEB_PAGE_OPEN_APP,
                    ),
                    WebSessionSiteSettingSpec(
                        id = WebSessionSiteSettingId.WEB_PAGE_GEOLOCATION,
                        title = "禁止网页获取位置",
                        description = "拒绝当前域名发起的网页定位请求",
                        feature = WebSessionSiteFeature.WEB_PAGE_GEOLOCATION,
                    ),
                    WebSessionSiteSettingSpec(
                        id = WebSessionSiteSettingId.WEBSITE_PASSWORD_SAVING,
                        title = "禁用网站密码保存与填充",
                        description = "不在当前域名捕获、读取或自动填充已保存的网站密码",
                        feature = WebSessionSiteFeature.WEBSITE_PASSWORD_SAVING,
                    ),
                ),
        ),
        WebSessionSiteSettingSection(
            title = "音视频",
            description = "限制当前域名的资源嗅探提示和自动悬浮播放",
            settings =
                listOf(
                    WebSessionSiteSettingSpec(
                        id = WebSessionSiteSettingId.MEDIA_CANDIDATE_BADGE,
                        title = "隐藏搜索栏嗅探入口",
                        description = "发现音视频资源时不在搜索栏显示资源入口",
                        feature = WebSessionSiteFeature.MEDIA_CANDIDATE_BADGE,
                    ),
                    WebSessionSiteSettingSpec(
                        id = WebSessionSiteSettingId.AUTOMATIC_FLOATING_PLAYBACK,
                        title = "禁用自动悬浮播放",
                        description = "当前域名发现推荐视频后不自动打开悬浮播放器",
                        feature = WebSessionSiteFeature.AUTOMATIC_FLOATING_PLAYBACK,
                    ),
                ),
        ),
    )

internal fun isWebSessionSiteSettingGloballyEnabled(
    id: WebSessionSiteSettingId,
    browserSettings: WebSessionBrowserSettings,
    adBlockState: BrowserAdBlockState,
    userScriptsAllowed: Boolean,
    networkProxyEnabled: Boolean = true,
): Boolean =
    when (id) {
        WebSessionSiteSettingId.NETWORK_PROXY -> networkProxyEnabled
        WebSessionSiteSettingId.AD_BLOCKING -> adBlockState.enabled
        WebSessionSiteSettingId.USER_SCRIPTS -> userScriptsAllowed
        WebSessionSiteSettingId.RETURN_WITHOUT_RELOAD ->
            browserSettings.returnWithoutReloadEnabled
        WebSessionSiteSettingId.SWIPE_HISTORY_NAVIGATION ->
            browserSettings.swipeHistoryNavigationEnabled
        WebSessionSiteSettingId.FORCE_PAGE_ZOOM ->
            browserSettings.forcePageZoomEnabled
        WebSessionSiteSettingId.WEB_ELEMENT_LONG_PRESS_MENU ->
            browserSettings.webElementLongPressMenuEnabled
        WebSessionSiteSettingId.WEB_PAGE_OPEN_APP ->
            browserSettings.allowWebPageOpenApp
        WebSessionSiteSettingId.WEB_PAGE_GEOLOCATION ->
            browserSettings.allowWebPageGeolocation
        WebSessionSiteSettingId.WEBSITE_PASSWORD_SAVING ->
            browserSettings.websitePasswordSavingEnabled
        WebSessionSiteSettingId.MEDIA_CANDIDATE_BADGE ->
            browserSettings.showMediaCandidateBadge
        WebSessionSiteSettingId.AUTOMATIC_FLOATING_PLAYBACK ->
            browserSettings.automaticFloatingPlaybackEnabled
    }

@Composable
internal fun WebSessionBrowserSiteSettingsSheet(
    domain: String?,
    browserSettings: WebSessionBrowserSettings,
    adBlockState: BrowserAdBlockState,
    userScriptsAllowed: Boolean,
    onSetFeatureDisabled: (String, WebSessionSiteFeature, Boolean) -> Unit,
    onSetAdBlockingDisabled: (String, Boolean) -> Unit,
    onClearSiteSettings: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    networkProxyEnabled: Boolean = true,
    resourceUrls: List<String> = emptyList(),
) {
    val mist = kiyoriMistBackdropColors()
    val activeOverrideCount =
        if (domain == null) {
            0
        } else {
            val featureCount = browserSettings.siteSettingsRule(domain)?.disabledFeatures?.size ?: 0
            val adBlockCount = if (domain in adBlockState.allowlistedDomains) 1 else 0
            featureCount + adBlockCount
        }
    Column(
        modifier = modifier
            .fillMaxSize()
            .kiyoriMistBackdrop(mist, glow = false),
    ) {
        WebSessionDrawerHeader(
            title = stringResource(R.string.web_session_site_config),
            leadingIcon = KiyoriActionIcons.siteSettings,
            tone = WebSessionBrowserMenuTone.SITE_CONFIG,
            countText = if (activeOverrideCount > 0) "${activeOverrideCount} 项已改" else null,
            keepActionsWithTitle = true,
            actions = {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.web_session_back),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
        )

        if (domain == null) {
            WebSessionEmptyState(
                icon = Icons.Filled.Language,
                title = "当前页面没有可配置的网站域名",
                message = "网站配置只适用于 HTTP 或 HTTPS 页面；本地文件、空白页和内部页面不会创建站点规则。",
                tone = WebSessionBrowserMenuTone.SITE_CONFIG,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
            )
        } else {
            WebSessionSiteSettingsContent(
                domain = domain,
                browserSettings = browserSettings,
                adBlockState = adBlockState,
                userScriptsAllowed = userScriptsAllowed,
                networkProxyEnabled = networkProxyEnabled,
                resourceUrls = resourceUrls,
                onSetFeatureDisabled = onSetFeatureDisabled,
                onSetAdBlockingDisabled = onSetAdBlockingDisabled,
                onClearSiteSettings = onClearSiteSettings,
            )
        }
    }
}

@Composable
private fun WebSessionSiteSettingsContent(
    domain: String,
    browserSettings: WebSessionBrowserSettings,
    adBlockState: BrowserAdBlockState,
    userScriptsAllowed: Boolean,
    networkProxyEnabled: Boolean,
    resourceUrls: List<String>,
    onSetFeatureDisabled: (String, WebSessionSiteFeature, Boolean) -> Unit,
    onSetAdBlockingDisabled: (String, Boolean) -> Unit,
    onClearSiteSettings: (String) -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val toneColors = WebSessionBrowserMenuTone.SITE_CONFIG.resolveColors()
    val exactAdBlockDisabled = domain in adBlockState.allowlistedDomains
    val matchedAdBlockDomain =
        resolveBrowserAdBlockAllowlistedDomain(domain, adBlockState.allowlistedDomains)
    val siteRule = browserSettings.siteSettingsRule(domain)
    val exactNetworkProxyDisabled =
        WebSessionSiteFeature.DISABLE_NETWORK_PROXY in siteRule?.disabledFeatures.orEmpty()
    val matchedNetworkProxyDomain =
        resolveWebSessionNetworkProxyDisabledDomain(domain, browserSettings.siteSettingsRules)
    val userscriptDisabledForSite =
        WebSessionSiteFeature.USER_SCRIPTS in siteRule?.disabledFeatures.orEmpty()
    val hasExactSiteSettings = siteRule != null || exactAdBlockDisabled

    LazyColumn(
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 6.dp,
            end = 16.dp,
            bottom = 26.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "site-settings-summary") {
            KiyoriGlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 18.dp,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        WebSessionBrowserMenuIconBadge(
                            imageVector = Icons.Filled.Language,
                            tone = WebSessionBrowserMenuTone.SITE_CONFIG,
                            contentDescription = null,
                            containerSize = 40.dp,
                            iconSize = 20.dp,
                            shape = CircleShape,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = domain,
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "仅对当前域名收紧限制 · 未设置时遵从全局",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        KiyoriStatusChip(
                            text =
                                when {
                                    !adBlockState.enabled -> "广告拦截全局关闭"
                                    matchedAdBlockDomain != null -> "广告拦截已禁"
                                    else -> "广告拦截生效"
                                },
                            tone =
                                when {
                                    !adBlockState.enabled -> null
                                    matchedAdBlockDomain != null -> KiyoriSemanticTone.ORANGE
                                    else -> KiyoriSemanticTone.GREEN
                                },
                            showDot = true,
                        )
                        KiyoriStatusChip(
                            text =
                                when {
                                    !networkProxyEnabled -> "应用代理未开"
                                    matchedNetworkProxyDomain != null -> "域名直连"
                                    else -> "应用代理"
                                },
                            tone =
                                when {
                                    !networkProxyEnabled -> null
                                    matchedNetworkProxyDomain != null -> KiyoriSemanticTone.CYAN
                                    else -> KiyoriSemanticTone.BLUE
                                },
                            showDot = true,
                        )
                        KiyoriStatusChip(
                            text =
                                when {
                                    !userScriptsAllowed -> "脚本全局关闭"
                                    userscriptDisabledForSite -> "脚本已禁"
                                    else -> "脚本允许"
                                },
                            tone =
                                when {
                                    !userScriptsAllowed -> null
                                    userscriptDisabledForSite -> KiyoriSemanticTone.ORANGE
                                    else -> KiyoriSemanticTone.PURPLE
                                },
                            showDot = true,
                        )
                    }
                }
            }
        }

        items(
            items = webSessionSiteSettingSections,
            key = WebSessionSiteSettingSection::title,
        ) { section ->
            WebSessionSiteSettingsSectionCard(
                section = section,
                domain = domain,
                browserSettings = browserSettings,
                adBlockState = adBlockState,
                userScriptsAllowed = userScriptsAllowed,
                networkProxyEnabled = networkProxyEnabled,
                matchedAdBlockDomain = matchedAdBlockDomain,
                exactAdBlockDisabled = exactAdBlockDisabled,
                matchedNetworkProxyDomain = matchedNetworkProxyDomain,
                exactNetworkProxyDisabled = exactNetworkProxyDisabled,
                onSetFeatureDisabled = onSetFeatureDisabled,
                onSetAdBlockingDisabled = onSetAdBlockingDisabled,
            )
        }

        browserSiteProxyDomains(
            pageDomain = domain, resourceUrls = resourceUrls, browserSettings = browserSettings,
            onSetFeatureDisabled = onSetFeatureDisabled,
        )

        item(key = "userscript-refresh-note") {
            KiyoriInlineNotice(
                title = "脚本禁用刷新说明",
                message =
                    "用户脚本禁用后会立即阻断新的脚本注入、桥接和联网能力；" +
                        "刷新当前页后，才能清除已经执行的页面脚本所造成的界面影响。",
                icon = Icons.Outlined.Info,
                tone = KiyoriSemanticTone.BLUE,
            )
        }

        if (hasExactSiteSettings) {
            item(key = "clear-site-settings") {
                KiyoriGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.28f),
                    onClick = {
                        if (siteRule != null) {
                            onClearSiteSettings(domain)
                        }
                        if (exactAdBlockDisabled) {
                            onSetAdBlockingDisabled(domain, false)
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteSweep,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "清除当前域名单独配置",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

private fun LazyListScope.browserSiteProxyDomains(
    pageDomain: String,
    resourceUrls: List<String>,
    browserSettings: WebSessionBrowserSettings,
    onSetFeatureDisabled: (String, WebSessionSiteFeature, Boolean) -> Unit,
) {
    val observed = browserProxyResourceDomains(resourceUrls, pageDomain)
    val saved = browserSettings.siteSettingsRules
        .filter { WebSessionSiteFeature.DISABLE_NETWORK_PROXY in it.disabledFeatures }.map { it.domain }
    item(key = "proxy-resource-summary") {
        val mist = kiyoriMistBackdropColors()
        val toneColors = WebSessionBrowserMenuTone.SITE_CONFIG.resolveColors()
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "资源域名直连",
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                KiyoriStatusChip(
                    text = "${observed.size} 个跨域域名",
                    tone = if (observed.isNotEmpty()) KiyoriSemanticTone.CYAN else null,
                )
            }
            KiyoriGlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "网页脚本、播放器和图片可能来自其他域名。以下为本页已观察到的未拦截请求，勾选后绕过应用代理。规则对所有标签中相同域名及子域名生效，系统 VPN/代理仍生效。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 12.dp),
                    )
                    if (observed.isEmpty()) {
                        HorizontalDivider(
                            thickness = KiyoriSurfaceTokens.outlineWidth,
                            color = mist.rowDivider,
                        )
                        Text(
                            text = "暂无跨域资源；请先加载页面并执行有问题的操作。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 15.dp, vertical = 12.dp),
                        )
                    } else {
                        observed.forEach { host ->
                            HorizontalDivider(
                                thickness = KiyoriSurfaceTokens.outlineWidth,
                                color = mist.rowDivider,
                            )
                            val matched = resolveWebSessionNetworkProxyDisabledDomain(host, browserSettings.siteSettingsRules)
                            val inherited = matched != null && matched != host
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .padding(horizontal = 15.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = host,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (inherited) {
                                        Text(
                                            text = "继承 $matched 的直连规则；可在下面移除",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                KiyoriSwitch(
                                    checked = matched != null,
                                    enabled = !inherited,
                                    accentColor = toneColors.icon,
                                    onCheckedChange = { disabled ->
                                        onSetFeatureDisabled(host, WebSessionSiteFeature.DISABLE_NETWORK_PROXY, disabled)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (saved.isNotEmpty()) {
        item(key = "proxy-saved-summary") {
            val mist = kiyoriMistBackdropColors()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(modifier = Modifier.padding(horizontal = 2.dp)) {
                    Text(
                        text = "已保存的直连域名",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "规则对所有标签生效；移除只恢复该域名的应用代理，不删除其他网站设置。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                KiyoriGlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        saved.forEachIndexed { index, host ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .padding(start = 15.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = host,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                TextButton(
                                    onClick = { onSetFeatureDisabled(host, WebSessionSiteFeature.DISABLE_NETWORK_PROXY, false) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("移除", color = MaterialTheme.colorScheme.error)
                                }
                            }
                            if (index != saved.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 15.dp),
                                    thickness = KiyoriSurfaceTokens.outlineWidth,
                                    color = mist.rowDivider,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WebSessionSiteSettingsSectionCard(
    section: WebSessionSiteSettingSection,
    domain: String,
    browserSettings: WebSessionBrowserSettings,
    adBlockState: BrowserAdBlockState,
    userScriptsAllowed: Boolean,
    networkProxyEnabled: Boolean,
    matchedAdBlockDomain: String?,
    exactAdBlockDisabled: Boolean,
    matchedNetworkProxyDomain: String?,
    exactNetworkProxyDisabled: Boolean,
    onSetFeatureDisabled: (String, WebSessionSiteFeature, Boolean) -> Unit,
    onSetAdBlockingDisabled: (String, Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = section.title,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        val mist = kiyoriMistBackdropColors()
        KiyoriGlassCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 16.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                section.settings.forEachIndexed { index, setting ->
                    val globalEnabled =
                        isWebSessionSiteSettingGloballyEnabled(
                            id = setting.id,
                            browserSettings = browserSettings,
                            adBlockState = adBlockState,
                            userScriptsAllowed = userScriptsAllowed,
                            networkProxyEnabled = networkProxyEnabled,
                        )
                    val inheritedAdBlockDisabled =
                        setting.id == WebSessionSiteSettingId.AD_BLOCKING &&
                            matchedAdBlockDomain != null &&
                            !exactAdBlockDisabled
                    val inheritedNetworkProxyDisabled =
                        setting.id == WebSessionSiteSettingId.NETWORK_PROXY &&
                            matchedNetworkProxyDomain != null &&
                            !exactNetworkProxyDisabled
                    val siteDisabled =
                        when (setting.id) {
                            WebSessionSiteSettingId.AD_BLOCKING -> matchedAdBlockDomain != null
                            WebSessionSiteSettingId.NETWORK_PROXY -> matchedNetworkProxyDomain != null
                            else ->
                                setting.feature in
                                    browserSettings
                                        .siteSettingsRule(domain)
                                        ?.disabledFeatures
                                        .orEmpty()
                        }
                    WebSessionSiteSettingRow(
                        setting = setting,
                        globalEnabled = globalEnabled,
                        siteDisabled = siteDisabled,
                        inheritedDisabledDomain =
                            when {
                                inheritedAdBlockDisabled -> matchedAdBlockDomain
                                inheritedNetworkProxyDisabled -> matchedNetworkProxyDomain
                                else -> null
                            },
                        enabled = !inheritedAdBlockDisabled && !inheritedNetworkProxyDisabled,
                        onCheckedChange = { disabled ->
                            if (setting.id == WebSessionSiteSettingId.AD_BLOCKING) {
                                onSetAdBlockingDisabled(domain, disabled)
                            } else {
                                onSetFeatureDisabled(
                                    domain,
                                    requireNotNull(setting.feature),
                                    disabled,
                                )
                            }
                        },
                    )
                    if (index != section.settings.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 15.dp),
                            color = mist.rowDivider,
                            thickness = KiyoriSurfaceTokens.outlineWidth,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WebSessionSiteSettingRow(
    setting: WebSessionSiteSettingSpec,
    globalEnabled: Boolean,
    siteDisabled: Boolean,
    inheritedDisabledDomain: String?,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val toneColors = WebSessionBrowserMenuTone.SITE_CONFIG.resolveColors()
    val statusText =
        when {
            inheritedDisabledDomain != null ->
                "由 $inheritedDisabledDomain 的上级域名规则禁用"
            !globalEnabled && siteDisabled ->
                "全局已关闭 · 已保留当前域名禁用"
            !globalEnabled ->
                "全局已关闭"
            siteDisabled ->
                "已对当前域名禁用"
            else ->
                "遵从全局 · 当前启用"
        }
    val statusColor =
        when {
            inheritedDisabledDomain != null || siteDisabled -> toneColors.icon
            globalEnabled -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = setting.title,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = setting.description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall,
            )
            Text(
                text = statusText,
                color = statusColor,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
            )
        }
        KiyoriSwitch(
            checked = siteDisabled,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            accentColor = toneColors.icon,
        )
    }
}
