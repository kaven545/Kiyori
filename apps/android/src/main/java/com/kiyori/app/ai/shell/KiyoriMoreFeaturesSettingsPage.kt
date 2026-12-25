package com.kiyori.app.ai.shell

import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kiyori.data.preferences.AgreementPreferences
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.feature.about.screens.getOpenSourceLibraries
import com.kiyori.integration.ai.onboarding.readKiyoriPermissionSnapshot
import com.kiyori.integration.ai.onboarding.summarizeKiyoriPermissions
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.network.KiyoriMihomoRuntimePhase
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import com.kiyori.platform.network.KiyoriNetworkProxyStoreState
import com.kiyori.platform.storage.KiyoriExportPreferences
import com.kiyori.runtime.tools.system.RootAuthorizer
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.KiyoriSettingsSection
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val KIYORI_MORE_FEATURES_SETTINGS_PAGE_TITLE = "更多功能"

internal enum class KiyoriMoreFeaturesSettingsAction {
    OPEN_PERMISSIONS,
    OPEN_STORAGE_PATHS,
    OPEN_ONBOARDING_REVIEW,
    OPEN_NETWORK_PROXY,
    OPEN_LOG_CONSOLE,
    OPEN_OPEN_SOURCE,
    OPEN_USER_AGREEMENT,
    OPEN_PRIVACY_POLICY,
}

internal data class KiyoriMoreFeaturesSettingsEntrySpec(
    val title: String,
    val description: String,
    val icon: ImageVector,
    val iconTone: KiyoriSemanticTone,
    val action: KiyoriMoreFeaturesSettingsAction,
)

internal data class KiyoriMoreFeaturesSettingsGroupSpec(
    val title: String,
    val description: String,
    val entries: List<KiyoriMoreFeaturesSettingsEntrySpec>,
)

internal val kiyoriMoreFeaturesSettingsGroups =
    listOf(
        KiyoriMoreFeaturesSettingsGroupSpec(
            title = "系统与网络",
            description = "集中管理设备授权、存储路径、应用内代理与运行诊断日志",
            entries =
                listOf(
                    KiyoriMoreFeaturesSettingsEntrySpec(
                        title = "权限管理",
                        description = "查看并授权应用权限、系统访问及无障碍 / Shizuku / Root 等高级设备能力",
                        icon = Icons.Outlined.Security,
                        iconTone = KiyoriSemanticTone.GREEN,
                        action = KiyoriMoreFeaturesSettingsAction.OPEN_PERMISSIONS,
                    ),
                    KiyoriMoreFeaturesSettingsEntrySpec(
                        title = "存储与路径",
                        description = "管理工作区、下载目录、主动导出根与 AI 产物保存位置",
                        icon = Icons.Outlined.Folder,
                        iconTone = KiyoriSemanticTone.PURPLE,
                        action = KiyoriMoreFeaturesSettingsAction.OPEN_STORAGE_PATHS,
                    ),
                    KiyoriMoreFeaturesSettingsEntrySpec(
                        title = "网络代理",
                        description = "管理应用内 Mihomo 订阅、节点测速、策略组与模块分流规则",
                        icon = Icons.Outlined.VpnKey,
                        iconTone = KiyoriSemanticTone.CYAN,
                        action = KiyoriMoreFeaturesSettingsAction.OPEN_NETWORK_PROXY,
                    ),
                    KiyoriMoreFeaturesSettingsEntrySpec(
                        title = "日志控制台",
                        description = "实时查看、按级别与模块筛选并导出应用、扩展、阅读及崩溃日志",
                        icon = Icons.Outlined.BugReport,
                        iconTone = KiyoriSemanticTone.CYAN,
                        action = KiyoriMoreFeaturesSettingsAction.OPEN_LOG_CONSOLE,
                    ),
                ),
        ),
        KiyoriMoreFeaturesSettingsGroupSpec(
            title = "开源与法律",
            description = "查阅开源组件许可证清单、服务条款与数据处理说明",
            entries =
                listOf(
                    KiyoriMoreFeaturesSettingsEntrySpec(
                        title = "开源协议",
                        description = "查看 Gradle、Rust 与原生闭环组件许可证正文及项目来源",
                        icon = Icons.Outlined.Code,
                        iconTone = KiyoriSemanticTone.ORANGE,
                        action = KiyoriMoreFeaturesSettingsAction.OPEN_OPEN_SOURCE,
                    ),
                    KiyoriMoreFeaturesSettingsEntrySpec(
                        title = "用户协议",
                        description = "了解原生模块服务边界、高影响操作准则与责任分配说明",
                        icon = Icons.Outlined.Description,
                        iconTone = KiyoriSemanticTone.BLUE,
                        action = KiyoriMoreFeaturesSettingsAction.OPEN_USER_AGREEMENT,
                    ),
                    KiyoriMoreFeaturesSettingsEntrySpec(
                        title = "隐私政策",
                        description = "了解本地存储、对外传输场景、加密边界与数据管理方式",
                        icon = Icons.Outlined.PrivacyTip,
                        iconTone = KiyoriSemanticTone.PURPLE,
                        action = KiyoriMoreFeaturesSettingsAction.OPEN_PRIVACY_POLICY,
                    ),
                ),
        ),
        KiyoriMoreFeaturesSettingsGroupSpec(
            title = "使用引导",
            description = "随时回顾核心入口与功能分布，不影响现有配置与数据",
            entries =
                listOf(
                    KiyoriMoreFeaturesSettingsEntrySpec(
                        title = "重新查看首次引导",
                        description = "从欢迎页重新浏览 6 步产品介绍；保留已有数据与授权",
                        icon = Icons.Outlined.AutoAwesome,
                        iconTone = KiyoriSemanticTone.BLUE,
                        action = KiyoriMoreFeaturesSettingsAction.OPEN_ONBOARDING_REVIEW,
                    ),
                ),
        ),
    )

private val moreFeaturesEntriesByAction: Map<KiyoriMoreFeaturesSettingsAction, KiyoriMoreFeaturesSettingsEntrySpec> =
    kiyoriMoreFeaturesSettingsGroups
        .flatMap(KiyoriMoreFeaturesSettingsGroupSpec::entries)
        .associateBy(KiyoriMoreFeaturesSettingsEntrySpec::action)

private fun moreFeatureEntry(
    action: KiyoriMoreFeaturesSettingsAction,
): KiyoriMoreFeaturesSettingsEntrySpec =
    requireNotNull(moreFeaturesEntriesByAction[action]) { "Missing more-feature entry for $action" }

/**
 * 重组后的「更多功能」展示分区（数据与存储 / 系统与隐私 / 帮助与关于），
 * 同时保留 `kiyoriMoreFeaturesSettingsGroups` 作为历史契约与测试兼容数据投影。
 */
internal val kiyoriMoreFeaturesDisplaySections: List<KiyoriMoreFeaturesSettingsGroupSpec> =
    listOf(
        KiyoriMoreFeaturesSettingsGroupSpec(
            title = "数据与存储",
            description = "管理工作区、下载目录、主动导出根与 AI 产物保存路径",
            entries = listOf(
                moreFeatureEntry(KiyoriMoreFeaturesSettingsAction.OPEN_STORAGE_PATHS),
            ),
        ),
        KiyoriMoreFeaturesSettingsGroupSpec(
            title = "系统与隐私",
            description = "集中管理应用与设备能力授权及应用内网络代理规则",
            entries = listOf(
                moreFeatureEntry(KiyoriMoreFeaturesSettingsAction.OPEN_PERMISSIONS),
                moreFeatureEntry(KiyoriMoreFeaturesSettingsAction.OPEN_NETWORK_PROXY),
            ),
        ),
        KiyoriMoreFeaturesSettingsGroupSpec(
            title = "帮助与关于",
            description = "随时回顾首次引导、排查诊断日志并查阅协议与开源许可",
            entries = listOf(
                moreFeatureEntry(KiyoriMoreFeaturesSettingsAction.OPEN_ONBOARDING_REVIEW),
                moreFeatureEntry(KiyoriMoreFeaturesSettingsAction.OPEN_LOG_CONSOLE).copy(
                    title = "日志",
                    description = "统一查看、筛选与导出应用、扩展、阅读、阅读崩溃与图片生成日志",
                ),
                moreFeatureEntry(KiyoriMoreFeaturesSettingsAction.OPEN_USER_AGREEMENT),
                moreFeatureEntry(KiyoriMoreFeaturesSettingsAction.OPEN_PRIVACY_POLICY),
                moreFeatureEntry(KiyoriMoreFeaturesSettingsAction.OPEN_OPEN_SOURCE),
            ),
        ),
    )

@Composable
internal fun KiyoriMoreFeaturesSettingsPage(
    onBack: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenStoragePaths: () -> Unit,
    onOpenOnboardingReview: () -> Unit,
    onOpenNetworkProxy: () -> Unit,
    onOpenLogConsole: () -> Unit = {},
    onOpenOpenSource: () -> Unit,
    onOpenUserAgreement: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val proxyManager = remember(context) { KiyoriNetworkProxyManager.getInstance(context) }
    val proxyStoreState by proxyManager.configState.collectAsState()
    val proxyRuntimeState by proxyManager.runtimeState.collectAsState()
    val externalRouteState by proxyManager.externalNetworkRouteState.collectAsState()
    val packageLoggingEnabled by KiyoriLogger.packageLoggingEnabled.collectAsState()
    val openSourceCount = remember { getOpenSourceLibraries().size }
    var resumeTick by remember { mutableIntStateOf(0) }
    var permissionBadge by remember { mutableStateOf<String?>(null) }
    var exportFolderLabel by remember { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(context.applicationContext, resumeTick) {
        // addObserver 会补发当前 ON_RESUME；只由该事件启动探测，避免初次组合和恢复各查一遍。
        if (resumeTick == 0) return@LaunchedEffect
        val (permText, exportText) =
            withContext(Dispatchers.IO) {
                val appContext = context.applicationContext
                RootAuthorizer.checkRootStatus(appContext)
                val summary = summarizeKiyoriPermissions(readKiyoriPermissionSnapshot(appContext))
                val total = summary.readyCount + summary.actionRequiredCount
                val perm = if (total > 0) "已授权 ${summary.readyCount}/$total" else null
                val savedExport = KiyoriExportPreferences.savedInput(appContext)
                val folder = File(savedExport).name.ifBlank { null }
                perm to folder
            }
        permissionBadge = permText
        exportFolderLabel = exportText
    }

    val proxyBadge =
        remember(proxyStoreState, proxyRuntimeState.phase, externalRouteState) {
            val config = (proxyStoreState as? KiyoriNetworkProxyStoreState.Ready)?.config
            when {
                config == null -> null
                config.subscriptions.isEmpty() -> "未配置"
                !config.enabled -> "已关闭"
                externalRouteState.isActiveForApp -> "系统接管"
                proxyRuntimeState.phase == KiyoriMihomoRuntimePhase.RUNNING -> "运行中"
                proxyRuntimeState.phase == KiyoriMihomoRuntimePhase.ERROR -> "异常"
                else -> "已开启"
            }
        }

    KiyoriCollapsingSettingsPage(
        title = KIYORI_MORE_FEATURES_SETTINGS_PAGE_TITLE,
        onBack = onBack,
        modifier = modifier,
    ) {
        items(
            items = kiyoriMoreFeaturesDisplaySections,
            key = KiyoriMoreFeaturesSettingsGroupSpec::title,
        ) { group ->
            KiyoriSettingsSection(
                title = group.title,
                footer = group.description,
            ) {
                group.entries.forEachIndexed { index, entry ->
                    val statusValue =
                        when (entry.action) {
                            KiyoriMoreFeaturesSettingsAction.OPEN_PERMISSIONS -> permissionBadge
                            KiyoriMoreFeaturesSettingsAction.OPEN_STORAGE_PATHS -> exportFolderLabel
                            KiyoriMoreFeaturesSettingsAction.OPEN_NETWORK_PROXY -> proxyBadge
                            KiyoriMoreFeaturesSettingsAction.OPEN_LOG_CONSOLE ->
                                if (packageLoggingEnabled) "扩展日志已开" else "5 个来源"
                            KiyoriMoreFeaturesSettingsAction.OPEN_OPEN_SOURCE -> "$openSourceCount 项"
                            KiyoriMoreFeaturesSettingsAction.OPEN_USER_AGREEMENT,
                            KiyoriMoreFeaturesSettingsAction.OPEN_PRIVACY_POLICY,
                            -> "v${AgreementPreferences.CURRENT_AGREEMENT_VERSION}"
                            KiyoriMoreFeaturesSettingsAction.OPEN_ONBOARDING_REVIEW -> "共 6 页"
                        }
                    KiyoriSettingsRow(
                        title = entry.title,
                        description = entry.description,
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = entry.icon,
                        iconTone = entry.iconTone,
                        value = statusValue,
                        onClick = {
                            when (entry.action) {
                                KiyoriMoreFeaturesSettingsAction.OPEN_PERMISSIONS ->
                                    onOpenPermissions()
                                KiyoriMoreFeaturesSettingsAction.OPEN_STORAGE_PATHS ->
                                    onOpenStoragePaths()
                                KiyoriMoreFeaturesSettingsAction.OPEN_ONBOARDING_REVIEW ->
                                    onOpenOnboardingReview()
                                KiyoriMoreFeaturesSettingsAction.OPEN_NETWORK_PROXY ->
                                    onOpenNetworkProxy()
                                KiyoriMoreFeaturesSettingsAction.OPEN_LOG_CONSOLE ->
                                    onOpenLogConsole()
                                KiyoriMoreFeaturesSettingsAction.OPEN_OPEN_SOURCE ->
                                    onOpenOpenSource()
                                KiyoriMoreFeaturesSettingsAction.OPEN_USER_AGREEMENT ->
                                    onOpenUserAgreement()
                                KiyoriMoreFeaturesSettingsAction.OPEN_PRIVACY_POLICY ->
                                    onOpenPrivacyPolicy()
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
