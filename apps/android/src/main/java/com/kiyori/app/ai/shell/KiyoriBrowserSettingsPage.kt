package com.kiyori.app.ai.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Cookie
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Swipe
import androidx.compose.material.icons.outlined.Tab
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.vector.ImageVector
import com.kiyori.design.theme.KiyoriSemanticTone
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserCredentialVaultSnapshot
import com.ai.assistance.operit.core.tools.defaultTool.websession.userscript.UserscriptExecutionWorld
import com.ai.assistance.operit.core.tools.defaultTool.websession.userscript.UserscriptListItem
import com.ai.assistance.operit.core.tools.defaultTool.websession.userscript.UserscriptPageRuntimeState
import com.kiyori.capability.browser.presentation.KiyoriBrowserWorkspaceRoute
import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.browser.browser.AUTOMATIC_FLOATING_MINIMUM_DURATION_OPTIONS_MILLIS
import com.kiyori.runtime.browser.browser.BrowserAdBlockStore
import com.kiyori.runtime.browser.browser.BrowserHomeMode
import com.kiyori.runtime.browser.browser.DEFAULT_BROWSER_HOME_URL
import com.kiyori.runtime.browser.browser.INITIAL_BROWSER_HOME_URL
import com.kiyori.runtime.browser.browser.WebSessionBrowserSettings
import com.kiyori.runtime.browser.browser.WebSessionHistoryStore
import com.kiyori.runtime.browser.browser.WebSessionSearchEngine
import com.kiyori.runtime.browser.browser.formatAutomaticFloatingMinimumDuration
import com.kiyori.runtime.browser.browser.formatWebTextZoomPercent
import com.kiyori.runtime.browser.browser.isSupportedBrowserHomeUrl
import com.kiyori.runtime.browser.browser.parseAutomaticFloatingDurationSeconds
import com.kiyori.runtime.browser.navigation.BrowserAddressResolver
import com.kiyori.runtime.browser.presentation.BrowserPresentationCoordinator
import com.kiyori.runtime.browser.userscript.isUserscriptRuntimePermissionActionEnabled
import com.kiyori.runtime.browser.userscript.ui.WebSessionUserscriptUiState
import com.kiyori.runtime.tools.builtin.standard.CookiePrivacyManager
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import java.net.URI
import java.util.Locale
import kotlinx.coroutines.launch

internal enum class KiyoriBrowserSettingsAction {
    TOGGLE_USER_SCRIPTS_ALLOWED,
    OPEN_PLUGIN_CENTER,
    OPEN_PLUGIN_PERMISSIONS,
    OPEN_PLUGIN_DIAGNOSTICS,
    OPEN_HOME_CUSTOMIZATION,
    TOGGLE_RETURN_WITHOUT_RELOAD,
    TOGGLE_SWIPE_HISTORY_NAVIGATION,
    TOGGLE_SEARCH_ENGINE_QUICK_SWITCH_BAR,
    TOGGLE_RESTORE_LAST_SEARCH_RESULT,
    TOGGLE_ASK_BEFORE_RESTORING_PAGES,
    TOGGLE_RETAIN_MULTIPLE_WINDOWS,
    TOGGLE_FORCE_PAGE_ZOOM,
    TOGGLE_WEB_ELEMENT_LONG_PRESS_MENU,
    OPEN_WEB_TEXT_SIZE,
    TOGGLE_SEARCH_BAR_SNIFFER_ENTRY,
    TOGGLE_AUTOMATIC_FLOATING_PLAYBACK,
    SELECT_AUTOMATIC_FLOATING_MINIMUM_DURATION,
    TOGGLE_WEB_PAGE_OPEN_APP,
    TOGGLE_WEB_PAGE_GEOLOCATION,
    TOGGLE_WEBSITE_PASSWORD_SAVING,
    OPEN_PASSWORD_MANAGER,
    OPEN_AD_BLOCK,
    CLEAR_COOKIES,
}

internal const val KIYORI_BROWSER_SETTINGS_PAGE_TITLE = "浏览器"

internal data class KiyoriBrowserSettingsEntrySpec(
    val title: String,
    val description: String,
    val kind: KiyoriSettingsRowKind,
    val action: KiyoriBrowserSettingsAction,
)

internal data class KiyoriBrowserSettingsGroupSpec(
    val title: String,
    val description: String,
    val entries: List<KiyoriBrowserSettingsEntrySpec>,
)

internal val kiyoriBrowserSettingsGroups =
    listOf(
        KiyoriBrowserSettingsGroupSpec(
            title = "网页扩展与脚本",
            description = "管理网页扩展、用户脚本授权、声明权限与运行诊断",
            entries =
                listOf(
                    browserToggle(
                        title = "允许用户脚本",
                        description = "允许已启用脚本在匹配网页中运行；关闭后保留脚本和启用状态",
                        action = KiyoriBrowserSettingsAction.TOGGLE_USER_SCRIPTS_ALLOWED,
                    ),
                    browserNavigation(
                        title = "扩展中心",
                        description = "查看当前页面的扩展提供者与已安装扩展",
                        action = KiyoriBrowserSettingsAction.OPEN_PLUGIN_CENTER,
                    ),
                    browserNavigation(
                        title = "扩展权限与网站范围",
                        description = "查看每个脚本声明的 GM 权限、联网范围和页面规则",
                        action = KiyoriBrowserSettingsAction.OPEN_PLUGIN_PERMISSIONS,
                    ),
                    browserNavigation(
                        title = "脚本诊断与日志",
                        description = "查看当前页命中、执行异常、排除规则和保留日志",
                        action = KiyoriBrowserSettingsAction.OPEN_PLUGIN_DIAGNOSTICS,
                    ),
                ),
        ),
        KiyoriBrowserSettingsGroupSpec(
            title = "主页与导航",
            description = "管理主页入口、网页历史返回方式和屏幕边缘前进后退手势",
            entries =
                listOf(
                    browserNavigation(
                        title = "网页主页",
                        description = "选择自定义网址或纯空白页",
                        action = KiyoriBrowserSettingsAction.OPEN_HOME_CUSTOMIZATION,
                    ),
                    browserToggle(
                        title = "返回不重载",
                        description = "网页后退时使用历史缓存，减少重新请求和页面状态丢失",
                        action = KiyoriBrowserSettingsAction.TOGGLE_RETURN_WITHOUT_RELOAD,
                    ),
                    browserToggle(
                        title = "滑屏前进后退",
                        description = "开启后从屏幕左右边缘滑动可在当前网页历史中前进或后退",
                        action =
                            KiyoriBrowserSettingsAction.TOGGLE_SWIPE_HISTORY_NAVIGATION,
                    ),
                    browserToggle(
                        title = "搜索引擎切换条",
                        description = "在搜索结果页顶栏下方显示搜索引擎快速切换条",
                        action =
                            KiyoriBrowserSettingsAction.TOGGLE_SEARCH_ENGINE_QUICK_SWITCH_BAR,
                    ),
                ),
        ),
        KiyoriBrowserSettingsGroupSpec(
            title = "启动与窗口",
            description = "控制浏览器冷启动恢复和普通窗口保留方式",
            entries =
                listOf(
                    browserToggle(
                        title = "恢复上次的搜索结果",
                        description = "开启后打开浏览器会自动打开上次未关闭的搜索结果页",
                        action =
                            KiyoriBrowserSettingsAction.TOGGLE_RESTORE_LAST_SEARCH_RESULT,
                    ),
                    browserToggle(
                        title = "询问是否恢复页面",
                        description = "开启后打开浏览器会先询问是否打开上次未关闭的页面",
                        action =
                            KiyoriBrowserSettingsAction.TOGGLE_ASK_BEFORE_RESTORING_PAGES,
                    ),
                    browserToggle(
                        title = "保留多窗口",
                        description = "开启后保留上次未关闭的普通窗口；无痕窗口不会写入恢复记录",
                        action =
                            KiyoriBrowserSettingsAction.TOGGLE_RETAIN_MULTIPLE_WINDOWS,
                    ),
                ),
        ),
        KiyoriBrowserSettingsGroupSpec(
            title = "网页显示",
            description = "控制网页缩放限制和站点正文的显示比例",
            entries =
                listOf(
                    browserToggle(
                        title = "强制页面缩放",
                        description = "忽略网页禁止缩放声明，始终允许双指缩放页面",
                        action = KiyoriBrowserSettingsAction.TOGGLE_FORCE_PAGE_ZOOM,
                    ),
                    browserNavigation(
                        title = "网页文字大小",
                        description = "调整所有网页正文的文字缩放比例并实时预览",
                        action = KiyoriBrowserSettingsAction.OPEN_WEB_TEXT_SIZE,
                    ),
                ),
        ),
        KiyoriBrowserSettingsGroupSpec(
            title = "网页交互",
            description = "管理网页内容长按、元素操作与系统原生文字选择的边界",
            entries =
                listOf(
                    browserToggle(
                        title = "长按网页元素菜单",
                        description = "长按链接、图片和普通元素时显示适配菜单；输入框仍使用系统原生选区",
                        action =
                            KiyoriBrowserSettingsAction
                                .TOGGLE_WEB_ELEMENT_LONG_PRESS_MENU,
                    ),
                ),
        ),
        KiyoriBrowserSettingsGroupSpec(
            title = "网站权限与数据",
            description = "管理网页外部能力、广告拦截、网站凭据和普通浏览数据",
            entries =
                listOf(
                    browserNavigation(
                        title = "广告拦截",
                        description = "管理网址过滤规则、元素隐藏、网站白名单与规则订阅",
                        action = KiyoriBrowserSettingsAction.OPEN_AD_BLOCK,
                    ),
                    browserToggle(
                        title = "允许网页打开应用",
                        description = "允许网页通过外部链接唤起已安装应用",
                        action = KiyoriBrowserSettingsAction.TOGGLE_WEB_PAGE_OPEN_APP,
                    ),
                    browserToggle(
                        title = "允许网页获取位置",
                        description = "允许网页在系统授权后请求设备位置",
                        action = KiyoriBrowserSettingsAction.TOGGLE_WEB_PAGE_GEOLOCATION,
                    ),
                    browserToggle(
                        title = "自动保存和填充网站密码",
                        description = "允许普通窗口安全保存并自动填充当前网站的账号密码",
                        action =
                            KiyoriBrowserSettingsAction
                                .TOGGLE_WEBSITE_PASSWORD_SAVING,
                    ),
                    browserNavigation(
                        title = "网站密码管理",
                        description = "管理普通窗口中安全保存并自动填充的网站账号密码",
                        action = KiyoriBrowserSettingsAction.OPEN_PASSWORD_MANAGER,
                    ),
                    browserNavigation(
                        title = "清除网站 Cookie",
                        description = "清除搜索工具、网页访问和内置浏览器保存的普通网站 Cookie",
                        action = KiyoriBrowserSettingsAction.CLEAR_COOKIES,
                    ),
                ),
        ),
        KiyoriBrowserSettingsGroupSpec(
            title = "音视频嗅探",
            description = "控制资源嗅探入口、自动悬浮视频播放和音视频识别策略",
            entries =
                listOf(
                    browserToggle(
                        title = "搜索栏嗅探入口",
                        description = "发现音视频资源后，在搜索栏右侧显示资源嗅探入口",
                        action = KiyoriBrowserSettingsAction.TOGGLE_SEARCH_BAR_SNIFFER_ENTRY,
                    ),
                    browserToggle(
                        title = "自动悬浮播放",
                        description = "已允许悬浮窗权限时，发现推荐视频后自动打开可在桌面播放的小窗",
                        action =
                            KiyoriBrowserSettingsAction.TOGGLE_AUTOMATIC_FLOATING_PLAYBACK,
                    ),
                    browserNavigation(
                        title = "自动悬浮最小时长",
                        description = "短于该时长的视频不会自动打开小窗；直播不受此限制",
                        action =
                            KiyoriBrowserSettingsAction
                                .SELECT_AUTOMATIC_FLOATING_MINIMUM_DURATION,
                    ),
                ),
        ),
    )

private fun browserNavigation(
    title: String,
    description: String,
    action: KiyoriBrowserSettingsAction,
): KiyoriBrowserSettingsEntrySpec =
    KiyoriBrowserSettingsEntrySpec(
        title = title,
        description = description,
        kind = KiyoriSettingsRowKind.NAVIGATION,
        action = action,
    )

private fun browserToggle(
    title: String,
    description: String,
    action: KiyoriBrowserSettingsAction,
): KiyoriBrowserSettingsEntrySpec =
    KiyoriBrowserSettingsEntrySpec(
        title = title,
        description = description,
        kind = KiyoriSettingsRowKind.TOGGLE,
        action = action,
    )

@Composable
internal fun KiyoriBrowserSettingsPage(
    route: KiyoriSettingsRoute,
    onBack: () -> Unit,
    onNavigate: (KiyoriSettingsRoute) -> Unit,
    onOpenBrowserWorkspace: (KiyoriBrowserWorkspaceRoute) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val coordinator =
        remember(context) {
            BrowserPresentationCoordinator.getInstance(context.applicationContext)
        }
    val adBlockStore = remember(context) { BrowserAdBlockStore.getInstance(context.applicationContext) }
    val historyStore = remember(context) { WebSessionHistoryStore.getInstance(context) }
    val scope = rememberCoroutineScope()
    val snackbar = rememberKiyoriSnackbarFeedback()
    val settings by coordinator.browserSettings.collectAsState()
    val adBlockState by adBlockStore.state.collectAsState()
    val credentialVaultState by coordinator.browserCredentialVaultState.collectAsState()
    val userscriptState by coordinator.userscriptState.collectAsState()
    val searchEngine by
        historyStore.searchEngineFlow.collectAsState(initial = WebSessionSearchEngine.DEFAULT)
    var showClearCookieConfirm by rememberSaveable { mutableStateOf(false) }
    var settingsSelection by remember { mutableStateOf<KiyoriSettingsSelection?>(null) }
    var showCustomFloatingDurationDialog by rememberSaveable { mutableStateOf(false) }
    var customFloatingDurationSeconds by rememberSaveable { mutableStateOf("60") }
    fun requestBack() {
        when {
            settingsSelection != null -> settingsSelection = null
            showCustomFloatingDurationDialog -> showCustomFloatingDurationDialog = false
            else -> onBack()
        }
    }

    fun openBrowserPluginRoute(route: KiyoriBrowserWorkspaceRoute) {
        onOpenBrowserWorkspace(route)
    }

    BackHandler(onBack = ::requestBack)

    when (route) {
        KiyoriSettingsRoute.BROWSER ->
            KiyoriBrowserSettingsDetailPage(
                settings = settings,
                userscriptState = userscriptState,
                onBack = ::requestBack,
                onSetUserScriptsAllowed = coordinator::setUserScriptsAllowed,
                onOpenPluginCenter = {
                    openBrowserPluginRoute(KiyoriBrowserWorkspaceRoute.Overview)
                },
                onOpenPluginPermissions = {
                    onNavigate(KiyoriSettingsRoute.BROWSER_PLUGIN_PERMISSIONS)
                },
                onOpenPluginDiagnostics = {
                    openBrowserPluginRoute(KiyoriBrowserWorkspaceRoute.Diagnostics)
                },
                onOpenHomeCustomization = {
                    onNavigate(KiyoriSettingsRoute.BROWSER_HOME_CUSTOMIZATION)
                },
                onSetReturnWithoutReloadEnabled =
                    coordinator::setReturnWithoutReloadEnabled,
                onSetSwipeHistoryNavigationEnabled =
                    coordinator::setSwipeHistoryNavigationEnabled,
                onSetSearchEngineQuickSwitchBarEnabled =
                    coordinator::setSearchEngineQuickSwitchBarEnabled,
                onSetRestoreLastSearchResultEnabled =
                    coordinator::setRestoreLastSearchResultEnabled,
                onSetAskBeforeRestoringPagesEnabled =
                    coordinator::setAskBeforeRestoringPagesEnabled,
                onSetRetainMultipleWindowsEnabled =
                    coordinator::setRetainMultipleWindowsEnabled,
                onSetForcePageZoomEnabled = coordinator::setForcePageZoomEnabled,
                onSetWebElementLongPressMenuEnabled =
                    coordinator::setWebElementLongPressMenuEnabled,
                onOpenWebTextSize = {
                    onNavigate(KiyoriSettingsRoute.BROWSER_TEXT_SIZE)
                },
                onSetShowMediaCandidateBadge = coordinator::setShowMediaCandidateBadge,
                onSetAutomaticFloatingPlaybackEnabled =
                    coordinator::setAutomaticFloatingPlaybackEnabled,
                onSelectAutomaticFloatingMinimumDuration = {
                    settingsSelection =
                        automaticFloatingMinimumDurationSelection(
                            settings = settings,
                            onSelect = coordinator::setAutomaticFloatingMinimumDurationMillis,
                            onCustom = {
                                customFloatingDurationSeconds =
                                    (settings.automaticFloatingMinimumDurationMillis / 1_000L)
                                        .toString()
                                showCustomFloatingDurationDialog = true
                            },
                        )
                },
                onSetAllowWebPageOpenApp = coordinator::setAllowWebPageOpenApp,
                onSetAllowWebPageGeolocation = coordinator::setAllowWebPageGeolocation,
                onSetWebsitePasswordSavingEnabled =
                    coordinator::setWebsitePasswordSavingEnabled,
                onOpenPasswordManager = {
                    onNavigate(KiyoriSettingsRoute.BROWSER_PASSWORD_MANAGER)
                },
                onOpenAdBlock = {
                    onNavigate(KiyoriSettingsRoute.AD_BLOCK_OVERVIEW)
                },
                adBlockEnabled = adBlockState.enabled,
                onClearCookies = { showClearCookieConfirm = true },
                credentialVaultState = credentialVaultState,
                snackbarHostState = snackbar.hostState,
                modifier = modifier,
            )
        KiyoriSettingsRoute.BROWSER_HOME_CUSTOMIZATION ->
            KiyoriBrowserHomepageCustomizationPage(
                currentHomeMode = settings.homeMode,
                customHomeUrl = settings.customHomeUrl,
                onBack = onBack,
                onSelectMode = { mode ->
                    coordinator.setBrowserHomeMode(mode)
                    snackbar.show(
                        when (mode) {
                            BrowserHomeMode.CUSTOM_URL -> "已切换为自定义网址"
                            BrowserHomeMode.BLANK -> "已切换为纯空白页"
                        },
                    )
                },
                onSaveCustomUrl = { value ->
                    val resolvedUrl = BrowserAddressResolver.resolve(value, searchEngine)
                    if (!isSupportedBrowserHomeUrl(resolvedUrl) ||
                        resolvedUrl.equals(DEFAULT_BROWSER_HOME_URL, ignoreCase = true)
                    ) {
                        snackbar.show("请输入 HTTP/HTTPS 网址；纯空白页请直接选择对应模式")
                        return@KiyoriBrowserHomepageCustomizationPage false
                    }
                    coordinator.setBrowserHomeSettings(
                        mode = BrowserHomeMode.CUSTOM_URL,
                        customUrl = resolvedUrl,
                    )
                    snackbar.show("自定义网址已保存并启用")
                    true
                },
                snackbarHostState = snackbar.hostState,
                modifier = modifier,
            )
        KiyoriSettingsRoute.BROWSER_PLUGIN_PERMISSIONS ->
            KiyoriBrowserPluginPermissionsPage(
                state = userscriptState,
                onBack = onBack,
                onSetUserScriptsAllowed = coordinator::setUserScriptsAllowed,
                onOpenUserscriptDetail = { scriptId ->
                    openBrowserPluginRoute(
                        KiyoriBrowserWorkspaceRoute.UserscriptDetail(scriptId),
                    )
                },
                modifier = modifier,
            )
        KiyoriSettingsRoute.BROWSER_TEXT_SIZE ->
            KiyoriBrowserTextSizePage(
                currentPercent = settings.webTextZoomPercent,
                onBack = onBack,
                onSetPercent = coordinator::setWebTextZoomPercent,
                modifier = modifier,
            )
        KiyoriSettingsRoute.BROWSER_PASSWORD_MANAGER ->
            KiyoriBrowserPasswordManagerPage(
                settings = settings,
                vaultState = credentialVaultState,
                onBack = onBack,
                onSetPasswordSavingEnabled =
                    coordinator::setWebsitePasswordSavingEnabled,
                onLoadCredential = coordinator::browserCredential,
                onUpdateCredential = coordinator::updateBrowserCredential,
                onDeleteCredential = coordinator::deleteBrowserCredential,
                modifier = modifier,
            )
        else -> Unit
    }

    if (showClearCookieConfirm) {
        KiyoriAlertDialog(
            onDismissRequest = { showClearCookieConfirm = false },
            title = { Text(stringResource(R.string.clear_cookies_dialog_title)) },
            text = { Text(stringResource(R.string.clear_cookies_dialog_message)) },
            confirmButton = {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        showClearCookieConfirm = false
                        scope.launch {
                            try {
                                CookiePrivacyManager.clearAllCookies()
                                snackbar.show(resources.getString(R.string.clear_cookies_success))
                            } catch (error: Exception) {
                                AppLogger.e(
                                    "KiyoriBrowserSettings",
                                    "Failed to clear cookies",
                                    error,
                                )
                                snackbar.show(resources.getString(R.string.clear_cookies_failed))
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.clear_cookies_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearCookieConfirm = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
    settingsSelection?.let { selection ->
        KiyoriSettingsSelectionSheet(
            selection = selection,
            onDismiss = { settingsSelection = null },
            onSelect = { option ->
                option.onSelect()
            },
        )
    }
    if (showCustomFloatingDurationDialog) {
        val parsedDuration =
            parseAutomaticFloatingDurationSeconds(customFloatingDurationSeconds)
        KiyoriAlertDialog(
            onDismissRequest = { showCustomFloatingDurationDialog = false },
            title = { Text("自定义自动悬浮时长") },
            text = {
                KiyoriOutlinedTextField(
                    value = customFloatingDurationSeconds,
                    onValueChange = { value ->
                        if (value.length <= 5 && value.all(Char::isDigit)) {
                            customFloatingDurationSeconds = value
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError =
                        customFloatingDurationSeconds.isNotBlank() && parsedDuration == null,
                    label = { Text("最小时长") },
                    suffix = { Text("秒") },
                    supportingText = {
                        Text(
                            if (
                                customFloatingDurationSeconds.isNotBlank() &&
                                    parsedDuration == null
                            ) {
                                "请输入 1–86400 秒"
                            } else {
                                "可精确到 1 秒，最长 24 小时"
                            },
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = parsedDuration != null,
                    onClick = {
                        parsedDuration?.let(
                            coordinator::setAutomaticFloatingMinimumDurationMillis,
                        )
                        showCustomFloatingDurationDialog = false
                    },
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomFloatingDurationDialog = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun KiyoriBrowserSettingsDetailPage(
    settings: WebSessionBrowserSettings,
    userscriptState: WebSessionUserscriptUiState,
    onBack: () -> Unit,
    onSetUserScriptsAllowed: (Boolean) -> Unit,
    onOpenPluginCenter: () -> Unit,
    onOpenPluginPermissions: () -> Unit,
    onOpenPluginDiagnostics: () -> Unit,
    onOpenHomeCustomization: () -> Unit,
    onSetReturnWithoutReloadEnabled: (Boolean) -> Unit,
    onSetSwipeHistoryNavigationEnabled: (Boolean) -> Unit,
    onSetSearchEngineQuickSwitchBarEnabled: (Boolean) -> Unit,
    onSetRestoreLastSearchResultEnabled: (Boolean) -> Unit,
    onSetAskBeforeRestoringPagesEnabled: (Boolean) -> Unit,
    onSetRetainMultipleWindowsEnabled: (Boolean) -> Unit,
    onSetForcePageZoomEnabled: (Boolean) -> Unit,
    onSetWebElementLongPressMenuEnabled: (Boolean) -> Unit,
    onOpenWebTextSize: () -> Unit,
    onSetShowMediaCandidateBadge: (Boolean) -> Unit,
    onSetAutomaticFloatingPlaybackEnabled: (Boolean) -> Unit,
    onSelectAutomaticFloatingMinimumDuration: () -> Unit,
    onSetAllowWebPageOpenApp: (Boolean) -> Unit,
    onSetAllowWebPageGeolocation: (Boolean) -> Unit,
    onSetWebsitePasswordSavingEnabled: (Boolean) -> Unit,
    onOpenPasswordManager: () -> Unit,
    onOpenAdBlock: () -> Unit,
    adBlockEnabled: Boolean,
    onClearCookies: () -> Unit,
    credentialVaultState: BrowserCredentialVaultSnapshot,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    KiyoriCollapsingSettingsPage(
        title = KIYORI_BROWSER_SETTINGS_PAGE_TITLE,
        onBack = onBack,
        modifier = modifier,
        snackbarHostState = snackbarHostState,
    ) {
        items(kiyoriBrowserSettingsGroups, key = KiyoriBrowserSettingsGroupSpec::title) { group ->
            KiyoriSettingsGroupSection(
                title = group.title,
                description = group.description,
            ) {
                group.entries.forEachIndexed { index, entry ->
                    val enabled =
                        isBrowserSettingRuntimeEnabled(entry, userscriptState, settings)
                    val checked =
                        browserSettingToggleValue(
                            entry = entry,
                            settings = settings,
                            userscriptState = userscriptState,
                        )
                    val (rowIcon, rowTone) = browserSettingVisual(entry.action)
                    KiyoriSettingsRow(
                        title = entry.title,
                        description = entry.description,
                        kind = entry.kind,
                        icon = rowIcon,
                        iconTone = rowTone,
                        value =
                            browserSettingValue(
                                entry = entry,
                                settings = settings,
                                userscriptState = userscriptState,
                                savedCredentialCount =
                                    credentialVaultState.credentials.size,
                                credentialVaultLoading =
                                    credentialVaultState.isLoading,
                                credentialVaultAvailable =
                                    credentialVaultState.isAvailable,
                                adBlockEnabled = adBlockEnabled,
                            ),
                        checked = checked,
                        enabled = enabled,
                        onClick = {
                            when (entry.action) {
                                KiyoriBrowserSettingsAction.TOGGLE_USER_SCRIPTS_ALLOWED ->
                                    onSetUserScriptsAllowed(!checked)
                                KiyoriBrowserSettingsAction.OPEN_PLUGIN_CENTER ->
                                    onOpenPluginCenter()
                                KiyoriBrowserSettingsAction.OPEN_PLUGIN_PERMISSIONS ->
                                    onOpenPluginPermissions()
                                KiyoriBrowserSettingsAction.OPEN_PLUGIN_DIAGNOSTICS ->
                                    onOpenPluginDiagnostics()
                                KiyoriBrowserSettingsAction.OPEN_HOME_CUSTOMIZATION ->
                                    onOpenHomeCustomization()
                                KiyoriBrowserSettingsAction.TOGGLE_RETURN_WITHOUT_RELOAD ->
                                    onSetReturnWithoutReloadEnabled(!checked)
                                KiyoriBrowserSettingsAction.TOGGLE_SWIPE_HISTORY_NAVIGATION ->
                                    onSetSwipeHistoryNavigationEnabled(!checked)
                                KiyoriBrowserSettingsAction.TOGGLE_SEARCH_ENGINE_QUICK_SWITCH_BAR ->
                                    onSetSearchEngineQuickSwitchBarEnabled(!checked)
                                KiyoriBrowserSettingsAction.TOGGLE_RESTORE_LAST_SEARCH_RESULT ->
                                    onSetRestoreLastSearchResultEnabled(!checked)
                                KiyoriBrowserSettingsAction.TOGGLE_ASK_BEFORE_RESTORING_PAGES ->
                                    onSetAskBeforeRestoringPagesEnabled(!checked)
                                KiyoriBrowserSettingsAction.TOGGLE_RETAIN_MULTIPLE_WINDOWS ->
                                    onSetRetainMultipleWindowsEnabled(!checked)
                                KiyoriBrowserSettingsAction.TOGGLE_FORCE_PAGE_ZOOM ->
                                    onSetForcePageZoomEnabled(!checked)
                                KiyoriBrowserSettingsAction
                                    .TOGGLE_WEB_ELEMENT_LONG_PRESS_MENU ->
                                    onSetWebElementLongPressMenuEnabled(!checked)
                                KiyoriBrowserSettingsAction.OPEN_WEB_TEXT_SIZE ->
                                    onOpenWebTextSize()
                                KiyoriBrowserSettingsAction.TOGGLE_SEARCH_BAR_SNIFFER_ENTRY ->
                                    onSetShowMediaCandidateBadge(!checked)
                                KiyoriBrowserSettingsAction.TOGGLE_AUTOMATIC_FLOATING_PLAYBACK ->
                                    onSetAutomaticFloatingPlaybackEnabled(!checked)
                                KiyoriBrowserSettingsAction
                                    .SELECT_AUTOMATIC_FLOATING_MINIMUM_DURATION ->
                                    onSelectAutomaticFloatingMinimumDuration()
                                KiyoriBrowserSettingsAction.TOGGLE_WEB_PAGE_OPEN_APP ->
                                    onSetAllowWebPageOpenApp(!checked)
                                KiyoriBrowserSettingsAction.TOGGLE_WEB_PAGE_GEOLOCATION ->
                                    onSetAllowWebPageGeolocation(!checked)
                                KiyoriBrowserSettingsAction
                                    .TOGGLE_WEBSITE_PASSWORD_SAVING ->
                                    onSetWebsitePasswordSavingEnabled(!checked)
                                KiyoriBrowserSettingsAction.OPEN_PASSWORD_MANAGER ->
                                    onOpenPasswordManager()
                                KiyoriBrowserSettingsAction.OPEN_AD_BLOCK ->
                                    onOpenAdBlock()
                                KiyoriBrowserSettingsAction.CLEAR_COOKIES ->
                                    onClearCookies()
                            }
                        },
                    )
                    if (index != group.entries.lastIndex) {
                        KiyoriSettingsDivider()
                    }
                }
            }
        }
    }
}

private fun browserSettingVisual(
    action: KiyoriBrowserSettingsAction,
): Pair<ImageVector, KiyoriSemanticTone> =
    when (action) {
        KiyoriBrowserSettingsAction.TOGGLE_USER_SCRIPTS_ALLOWED -> Icons.Outlined.Code to KiyoriSemanticTone.PURPLE
        KiyoriBrowserSettingsAction.OPEN_PLUGIN_CENTER -> Icons.Outlined.Extension to KiyoriSemanticTone.BLUE
        KiyoriBrowserSettingsAction.OPEN_PLUGIN_PERMISSIONS -> Icons.Outlined.Security to KiyoriSemanticTone.GREEN
        KiyoriBrowserSettingsAction.OPEN_PLUGIN_DIAGNOSTICS -> Icons.Outlined.BugReport to KiyoriSemanticTone.ORANGE
        KiyoriBrowserSettingsAction.OPEN_HOME_CUSTOMIZATION -> Icons.Outlined.Home to KiyoriSemanticTone.BLUE
        KiyoriBrowserSettingsAction.TOGGLE_RETURN_WITHOUT_RELOAD -> Icons.Outlined.History to KiyoriSemanticTone.CYAN
        KiyoriBrowserSettingsAction.TOGGLE_SWIPE_HISTORY_NAVIGATION -> Icons.Outlined.Swipe to KiyoriSemanticTone.GREEN
        KiyoriBrowserSettingsAction.TOGGLE_SEARCH_ENGINE_QUICK_SWITCH_BAR -> Icons.Outlined.Search to KiyoriSemanticTone.PURPLE
        KiyoriBrowserSettingsAction.TOGGLE_RESTORE_LAST_SEARCH_RESULT -> Icons.Outlined.Restore to KiyoriSemanticTone.BLUE
        KiyoriBrowserSettingsAction.TOGGLE_ASK_BEFORE_RESTORING_PAGES -> Icons.Outlined.HelpOutline to KiyoriSemanticTone.ORANGE
        KiyoriBrowserSettingsAction.TOGGLE_RETAIN_MULTIPLE_WINDOWS -> Icons.Outlined.Tab to KiyoriSemanticTone.CYAN
        KiyoriBrowserSettingsAction.TOGGLE_FORCE_PAGE_ZOOM -> Icons.Outlined.ZoomIn to KiyoriSemanticTone.BLUE
        KiyoriBrowserSettingsAction.OPEN_WEB_TEXT_SIZE -> Icons.Outlined.FormatSize to KiyoriSemanticTone.PURPLE
        KiyoriBrowserSettingsAction.TOGGLE_WEB_ELEMENT_LONG_PRESS_MENU -> Icons.Outlined.TouchApp to KiyoriSemanticTone.CYAN
        KiyoriBrowserSettingsAction.TOGGLE_SEARCH_BAR_SNIFFER_ENTRY -> Icons.Outlined.VideoLibrary to KiyoriSemanticTone.ORANGE
        KiyoriBrowserSettingsAction.TOGGLE_AUTOMATIC_FLOATING_PLAYBACK -> Icons.Outlined.PictureInPictureAlt to KiyoriSemanticTone.PINK
        KiyoriBrowserSettingsAction.SELECT_AUTOMATIC_FLOATING_MINIMUM_DURATION -> Icons.Outlined.Timer to KiyoriSemanticTone.PURPLE
        KiyoriBrowserSettingsAction.TOGGLE_WEB_PAGE_OPEN_APP -> Icons.AutoMirrored.Outlined.OpenInNew to KiyoriSemanticTone.BLUE
        KiyoriBrowserSettingsAction.TOGGLE_WEB_PAGE_GEOLOCATION -> Icons.Outlined.LocationOn to KiyoriSemanticTone.GREEN
        KiyoriBrowserSettingsAction.TOGGLE_WEBSITE_PASSWORD_SAVING -> Icons.Outlined.Password to KiyoriSemanticTone.CYAN
        KiyoriBrowserSettingsAction.OPEN_PASSWORD_MANAGER -> Icons.Outlined.Key to KiyoriSemanticTone.ORANGE
        KiyoriBrowserSettingsAction.OPEN_AD_BLOCK -> Icons.Outlined.Shield to KiyoriSemanticTone.GREEN
        KiyoriBrowserSettingsAction.CLEAR_COOKIES -> Icons.Outlined.Cookie to KiyoriSemanticTone.RED
    }

internal fun isBrowserSettingRuntimeEnabled(
    entry: KiyoriBrowserSettingsEntrySpec,
    userscriptState: WebSessionUserscriptUiState,
    settings: WebSessionBrowserSettings = WebSessionBrowserSettings(),
): Boolean =
    when (entry.action) {
        KiyoriBrowserSettingsAction.TOGGLE_USER_SCRIPTS_ALLOWED ->
            isUserscriptRuntimePermissionActionEnabled(
                runtimeSupported = userscriptState.supportState.isSupported,
                userScriptsAllowed = userscriptState.userScriptsAllowed,
            )
        KiyoriBrowserSettingsAction.SELECT_AUTOMATIC_FLOATING_MINIMUM_DURATION ->
            settings.automaticFloatingPlaybackEnabled
        else -> true
    }

internal fun browserSettingValue(
    entry: KiyoriBrowserSettingsEntrySpec,
    settings: WebSessionBrowserSettings,
    userscriptState: WebSessionUserscriptUiState = WebSessionUserscriptUiState(),
    savedCredentialCount: Int = 0,
    credentialVaultLoading: Boolean = false,
    credentialVaultAvailable: Boolean = true,
    adBlockEnabled: Boolean = true,
): String? =
    if (entry.kind != KiyoriSettingsRowKind.NAVIGATION) {
        null
    } else {
        when (entry.action) {
            KiyoriBrowserSettingsAction.OPEN_PLUGIN_CENTER ->
                browserPluginCenterSummary(userscriptState)
            KiyoriBrowserSettingsAction.OPEN_PLUGIN_PERMISSIONS ->
                browserPluginPermissionSummary(userscriptState)
            KiyoriBrowserSettingsAction.OPEN_PLUGIN_DIAGNOSTICS ->
                browserPluginDiagnosticsSummary(userscriptState)
            KiyoriBrowserSettingsAction.OPEN_HOME_CUSTOMIZATION ->
                formatBrowserHomeSummary(settings)
            KiyoriBrowserSettingsAction.OPEN_WEB_TEXT_SIZE ->
                formatWebTextZoomPercent(settings.webTextZoomPercent)
            KiyoriBrowserSettingsAction.SELECT_AUTOMATIC_FLOATING_MINIMUM_DURATION ->
                formatAutomaticFloatingMinimumDuration(
                    settings.automaticFloatingMinimumDurationMillis,
                )
            KiyoriBrowserSettingsAction.OPEN_PASSWORD_MANAGER ->
                when {
                    credentialVaultLoading -> "解锁中"
                    credentialVaultAvailable -> "$savedCredentialCount 项"
                    else -> "不可用"
                }
            KiyoriBrowserSettingsAction.OPEN_AD_BLOCK ->
                if (adBlockEnabled) "已开启" else "已关闭"
            KiyoriBrowserSettingsAction.CLEAR_COOKIES -> null
            KiyoriBrowserSettingsAction.TOGGLE_USER_SCRIPTS_ALLOWED,
            KiyoriBrowserSettingsAction.TOGGLE_RETURN_WITHOUT_RELOAD,
            KiyoriBrowserSettingsAction.TOGGLE_SWIPE_HISTORY_NAVIGATION,
            KiyoriBrowserSettingsAction.TOGGLE_SEARCH_ENGINE_QUICK_SWITCH_BAR,
            KiyoriBrowserSettingsAction.TOGGLE_RESTORE_LAST_SEARCH_RESULT,
            KiyoriBrowserSettingsAction.TOGGLE_ASK_BEFORE_RESTORING_PAGES,
            KiyoriBrowserSettingsAction.TOGGLE_RETAIN_MULTIPLE_WINDOWS,
            KiyoriBrowserSettingsAction.TOGGLE_FORCE_PAGE_ZOOM,
            KiyoriBrowserSettingsAction.TOGGLE_WEB_ELEMENT_LONG_PRESS_MENU,
            KiyoriBrowserSettingsAction.TOGGLE_SEARCH_BAR_SNIFFER_ENTRY,
            KiyoriBrowserSettingsAction.TOGGLE_AUTOMATIC_FLOATING_PLAYBACK,
            KiyoriBrowserSettingsAction.TOGGLE_WEB_PAGE_OPEN_APP,
            KiyoriBrowserSettingsAction.TOGGLE_WEB_PAGE_GEOLOCATION,
            KiyoriBrowserSettingsAction.TOGGLE_WEBSITE_PASSWORD_SAVING -> null
        }
    }

internal fun browserSettingToggleValue(
    entry: KiyoriBrowserSettingsEntrySpec,
    settings: WebSessionBrowserSettings,
    userscriptState: WebSessionUserscriptUiState,
): Boolean =
    when (entry.action) {
        KiyoriBrowserSettingsAction.TOGGLE_USER_SCRIPTS_ALLOWED ->
            userscriptState.userScriptsAllowed
        KiyoriBrowserSettingsAction.TOGGLE_RETURN_WITHOUT_RELOAD ->
            settings.returnWithoutReloadEnabled
        KiyoriBrowserSettingsAction.TOGGLE_SWIPE_HISTORY_NAVIGATION ->
            settings.swipeHistoryNavigationEnabled
        KiyoriBrowserSettingsAction.TOGGLE_SEARCH_ENGINE_QUICK_SWITCH_BAR ->
            settings.searchEngineQuickSwitchBarEnabled
        KiyoriBrowserSettingsAction.TOGGLE_RESTORE_LAST_SEARCH_RESULT ->
            settings.restoreLastSearchResultEnabled
        KiyoriBrowserSettingsAction.TOGGLE_ASK_BEFORE_RESTORING_PAGES ->
            settings.askBeforeRestoringPagesEnabled
        KiyoriBrowserSettingsAction.TOGGLE_RETAIN_MULTIPLE_WINDOWS ->
            settings.retainMultipleWindowsEnabled
        KiyoriBrowserSettingsAction.TOGGLE_FORCE_PAGE_ZOOM ->
            settings.forcePageZoomEnabled
        KiyoriBrowserSettingsAction.TOGGLE_WEB_ELEMENT_LONG_PRESS_MENU ->
            settings.webElementLongPressMenuEnabled
        KiyoriBrowserSettingsAction.TOGGLE_SEARCH_BAR_SNIFFER_ENTRY ->
            settings.showMediaCandidateBadge
        KiyoriBrowserSettingsAction.TOGGLE_AUTOMATIC_FLOATING_PLAYBACK ->
            settings.automaticFloatingPlaybackEnabled
        KiyoriBrowserSettingsAction.TOGGLE_WEB_PAGE_OPEN_APP ->
            settings.allowWebPageOpenApp
        KiyoriBrowserSettingsAction.TOGGLE_WEB_PAGE_GEOLOCATION ->
            settings.allowWebPageGeolocation
        KiyoriBrowserSettingsAction.TOGGLE_WEBSITE_PASSWORD_SAVING ->
            settings.websitePasswordSavingEnabled
        KiyoriBrowserSettingsAction.OPEN_PLUGIN_CENTER,
        KiyoriBrowserSettingsAction.OPEN_PLUGIN_PERMISSIONS,
        KiyoriBrowserSettingsAction.OPEN_PLUGIN_DIAGNOSTICS,
        KiyoriBrowserSettingsAction.OPEN_HOME_CUSTOMIZATION,
        KiyoriBrowserSettingsAction.OPEN_WEB_TEXT_SIZE,
        KiyoriBrowserSettingsAction.SELECT_AUTOMATIC_FLOATING_MINIMUM_DURATION,
        KiyoriBrowserSettingsAction.OPEN_PASSWORD_MANAGER,
        KiyoriBrowserSettingsAction.OPEN_AD_BLOCK,
        KiyoriBrowserSettingsAction.CLEAR_COOKIES -> false
    }

internal fun automaticFloatingMinimumDurationSelection(
    settings: WebSessionBrowserSettings,
    onSelect: (Long) -> Unit,
    onCustom: () -> Unit,
): KiyoriSettingsSelection {
    val currentDuration = settings.automaticFloatingMinimumDurationMillis
    return KiyoriSettingsSelection(
        title = "自动悬浮最小时长",
        currentValue = formatAutomaticFloatingMinimumDuration(currentDuration),
        options =
            AUTOMATIC_FLOATING_MINIMUM_DURATION_OPTIONS_MILLIS.map { durationMillis ->
                KiyoriSettingsSelectionOption(
                    label = formatAutomaticFloatingMinimumDuration(durationMillis),
                    description = "视频时长达到此值后才允许自动打开小窗",
                    selected = currentDuration == durationMillis,
                    onSelect = { onSelect(durationMillis) },
                )
            } +
                KiyoriSettingsSelectionOption(
                    label = "自定义时长",
                    description = "输入 1–86400 秒，可精确到 1 秒",
                    selected =
                        currentDuration !in
                            AUTOMATIC_FLOATING_MINIMUM_DURATION_OPTIONS_MILLIS,
                    onSelect = onCustom,
                ),
    )
}

internal fun browserPluginCenterSummary(state: WebSessionUserscriptUiState): String =
    "1 个扩展 · ${state.installedScripts.size} 个脚本"

internal fun browserPluginLogSummary(state: WebSessionUserscriptUiState): String =
    "${state.recentLogs.size} 条保留日志"

internal fun browserPluginDiagnosticsSummary(state: WebSessionUserscriptUiState): String =
    "${browserPluginCurrentPageSummary(state)} · ${browserPluginLogSummary(state)}"

internal fun browserPluginPermissionSummary(state: WebSessionUserscriptUiState): String {
    if (state.installedScripts.isEmpty()) {
        return "暂无已安装脚本"
    }
    val grantCount = state.installedScripts.sumOf { script -> script.grants.distinct().size }
    val siteCount =
        state.installedScripts.sumOf { script ->
            (script.matches + script.includes + script.connects).distinct().size
        }
    return "${state.installedScripts.size} 个脚本 · $grantCount 项权限 · $siteCount 个范围"
}

internal fun browserPluginCurrentPageSummary(state: WebSessionUserscriptUiState): String {
    if (!state.supportState.isSupported) {
        return "运行环境不可用"
    }
    if (!state.userScriptsAllowed) {
        return "用户脚本未授权"
    }
    if (state.currentPageUrl.isNullOrBlank() || state.currentPageUrl == "about:blank") {
        return "无活动页面"
    }
    val statuses = state.currentPageStatuses.values
    val errorCount = statuses.count { status -> status.state == UserscriptPageRuntimeState.ERROR }
    if (errorCount > 0) {
        return "$errorCount 个异常"
    }
    val activeCount =
        statuses.count { status ->
            status.state in
                setOf(
                    UserscriptPageRuntimeState.MATCHED,
                    UserscriptPageRuntimeState.QUEUED,
                    UserscriptPageRuntimeState.RUNNING,
                    UserscriptPageRuntimeState.SUCCESS,
                )
        }
    val notMatchedCount =
        statuses.count { status -> status.state == UserscriptPageRuntimeState.NOT_MATCHED }
    return when {
        activeCount > 0 && notMatchedCount > 0 ->
            "$activeCount 个命中 · $notMatchedCount 个未命中"
        activeCount > 0 -> "$activeCount 个命中"
        notMatchedCount > 0 -> "$notMatchedCount 个未命中"
        else -> "当前页无脚本状态"
    }
}

internal fun browserPluginScriptPermissionDescription(script: UserscriptListItem): String {
    val executionWorld =
        when (script.executionWorld) {
            UserscriptExecutionWorld.PAGE -> "页面世界"
            UserscriptExecutionWorld.ISOLATED -> "隔离世界"
            null -> "执行世界未确定"
        }
    val pageRules =
        (script.matches + script.includes + script.excludes + script.excludeMatches)
            .distinct()
    val connectRules = script.connects.distinct()
    return buildList {
        add(executionWorld)
        add("${script.grants.distinct().size} 项权限")
        add(
            if (pageRules.isEmpty()) {
                "页面：全部页面"
            } else {
                "页面：" + summarizeBrowserPluginRules(pageRules)
            },
        )
        add(
            if (connectRules.isEmpty()) {
                "联网：仅页面同源"
            } else {
                "联网：" + summarizeBrowserPluginRules(connectRules)
            },
        )
        if (script.unknownGrants.isNotEmpty()) {
            add("${script.unknownGrants.size} 项未知权限")
        }
        if (script.blockedReasons.isNotEmpty()) {
            add("${script.blockedReasons.size} 项阻塞")
        }
    }.joinToString(" · ")
}

private fun summarizeBrowserPluginRules(rules: List<String>): String {
    val visible = rules.take(2).joinToString("、")
    return if (rules.size > 2) {
        "$visible 等 ${rules.size} 项"
    } else {
        visible
    }
}

internal fun formatBrowserHomeUrl(url: String): String =
    if (url.equals(DEFAULT_BROWSER_HOME_URL, ignoreCase = true)) "空白页" else url

internal fun formatBrowserHomeSummary(settings: WebSessionBrowserSettings): String =
    when (settings.homeMode) {
        BrowserHomeMode.BLANK -> "纯空白页"
        BrowserHomeMode.CUSTOM_URL ->
            "自定义网址 · ${formatBrowserHomeHost(settings.customHomeUrl)}"
    }

private fun formatBrowserHomeHost(url: String): String {
    val uri = runCatching { URI(url.trim()) }.getOrNull()
    val host = uri?.host?.lowercase(Locale.ROOT)
    if (host.isNullOrBlank()) {
        return url.trim()
    }
    val path = uri.path.orEmpty().takeIf { value -> value.isNotBlank() && value != "/" }
    return host + (path ?: "")
}

@Composable
private fun KiyoriBrowserPluginPermissionsPage(
    state: WebSessionUserscriptUiState,
    onBack: () -> Unit,
    onSetUserScriptsAllowed: (Boolean) -> Unit,
    onOpenUserscriptDetail: (Long) -> Unit,
    modifier: Modifier,
) {
    KiyoriCollapsingSettingsPage(
        title = "扩展权限与网站范围",
        onBack = onBack,
        modifier = modifier,
    ) {
        item {
            KiyoriSettingsGroupSection(
                title = "运行授权",
                description = browserPluginRuntimeAuthorizationDescription(state),
            ) {
                KiyoriSettingsRow(
                    title = "允许用户脚本",
                    description = "允许已启用脚本在匹配网页中运行",
                    kind = KiyoriSettingsRowKind.TOGGLE,
                    checked = state.userScriptsAllowed,
                    enabled =
                        isUserscriptRuntimePermissionActionEnabled(
                            runtimeSupported = state.supportState.isSupported,
                            userScriptsAllowed = state.userScriptsAllowed,
                        ),
                    onClick = { onSetUserScriptsAllowed(!state.userScriptsAllowed) },
                )
            }
        }
        item {
            KiyoriSettingsGroupSection(
                title = "脚本声明权限与网站",
                description =
                    if (state.installedScripts.isEmpty()) {
                        "尚未安装网页脚本"
                    } else {
                        "点击脚本进入完整管理页；这里不把脚本声明权限伪装成独立授权开关"
                    },
            ) {
                if (state.installedScripts.isEmpty()) {
                    Text(
                        text = "暂无已安装脚本；可从扩展中心右上角加号通过 URL、本地文件或扩展库安装",
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    state.installedScripts.forEachIndexed { index, script ->
                        KiyoriSettingsRow(
                            title = script.name,
                            description = browserPluginScriptPermissionDescription(script),
                            kind = KiyoriSettingsRowKind.NAVIGATION,
                            value =
                                when {
                                    script.blockedReasons.isNotEmpty() -> "不可运行"
                                    script.unknownGrants.isNotEmpty() -> "需审查"
                                    script.enabled -> "已启用"
                                    else -> "已停用"
                                },
                            onClick = { onOpenUserscriptDetail(script.id) },
                        )
                        if (index != state.installedScripts.lastIndex) {
                            KiyoriSettingsDivider()
                        }
                    }
                }
            }
        }
    }
}

private fun browserPluginRuntimeAuthorizationDescription(
    state: WebSessionUserscriptUiState,
): String =
    buildString {
        append(if (state.supportState.isSupported) "当前运行环境可用" else "当前运行环境不可用")
        state.supportState.reason
            ?.takeIf(String::isNotBlank)
            ?.let { reason ->
                append("：")
                append(reason)
            }
        append("；总授权由 userscript registry 唯一持有，关闭后不会删除脚本或修改启用状态")
    }

@Composable
private fun KiyoriBrowserHomepageCustomizationPage(
    currentHomeMode: BrowserHomeMode,
    customHomeUrl: String,
    onBack: () -> Unit,
    onSelectMode: (BrowserHomeMode) -> Unit,
    onSaveCustomUrl: (String) -> Boolean,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier,
) {
    var showEditDialog by rememberSaveable { mutableStateOf(false) }

    KiyoriCollapsingSettingsPage(
        title = "网页主页",
        onBack = onBack,
        modifier = modifier,
        snackbarHostState = snackbarHostState,
    ) {
        item {
            KiyoriSettingsGroupSection(
                title = "打开方式",
                description = "主页按钮、新建标签页和冷启动入口使用这里的选择；切换不会打断当前网页",
            ) {
                BrowserHomeModeOption(
                    selected = currentHomeMode == BrowserHomeMode.CUSTOM_URL,
                    title = "自定义网址",
                    description = "使用你指定的 HTTP/HTTPS 地址作为主页和新标签页入口",
                    icon = Icons.Outlined.Language,
                    onClick = { onSelectMode(BrowserHomeMode.CUSTOM_URL) },
                )
                KiyoriSettingsDivider()
                BrowserHomeModeOption(
                    selected = currentHomeMode == BrowserHomeMode.BLANK,
                    title = "纯空白页",
                    description = "只保留浏览器地址栏、标签页和工具箱，不加载任何网页",
                    icon = Icons.Outlined.CropSquare,
                    onClick = { onSelectMode(BrowserHomeMode.BLANK) },
                )
            }
        }
        if (currentHomeMode == BrowserHomeMode.CUSTOM_URL) {
            item {
                KiyoriSettingsGroupSection(
                    title = "自定义网址",
                    description = "仅在选择“自定义网址”时生效；修改后立即用于主页和新标签页",
                ) {
                    KiyoriSettingsRow(
                        title = "当前网址",
                        description = customHomeUrl,
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        value = "修改",
                        onClick = { showEditDialog = true },
                    )
                }
            }
        }
    }

    if (showEditDialog) {
        KiyoriBrowserHomepageEditDialog(
            initialValue = customHomeUrl,
            onDismiss = { showEditDialog = false },
            onConfirm = { value ->
                if (onSaveCustomUrl(value)) {
                    showEditDialog = false
                }
            },
        )
    }
}

@Composable
private fun BrowserHomeModeOption(
    selected: Boolean,
    title: String,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    val colors = com.kiyori.design.theme.LocalKiyoriSettingsColors.current
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .selectable(
                    selected = selected,
                    onClick = onClick,
                    role = Role.RadioButton,
                )
                .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) colors.accent else colors.secondaryText,
            modifier = Modifier.size(24.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = colors.primaryText,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        RadioButton(
            selected = selected,
            onClick = null,
            colors =
                RadioButtonDefaults.colors(
                    selectedColor = colors.accent,
                    unselectedColor = colors.mutedIcon,
                ),
        )
    }
}

@Composable
private fun KiyoriBrowserHomepageEditDialog(
    initialValue: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var inputValue by remember(initialValue) { mutableStateOf(initialValue) }

    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = "自定义主页入口",
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            KiyoriOutlinedTextField(
                value = inputValue,
                onValueChange = { inputValue = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("网址") },
                placeholder = { Text("输入 HTTP/HTTPS 网址") },
                supportingText = {
                    Text("可以输入完整网址、域名或搜索词；纯空白页请在上方选择对应模式。")
                },
                colors = kiyoriSettingsOutlinedTextFieldColors(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(inputValue.trim()) }) {
                Text(
                    text = "保存",
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = "取消",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium,
                )
            }
        },
    )
}
