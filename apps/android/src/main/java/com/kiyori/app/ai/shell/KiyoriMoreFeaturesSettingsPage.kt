package com.kiyori.app.ai.shell

import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.kiyori.design.theme.KiyoriSemanticTone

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
            description = "管理 Kiyori 在设备上运行所需的授权和系统访问能力",
            entries =
                listOf(
                    KiyoriMoreFeaturesSettingsEntrySpec(
                        title = "权限管理",
                        description = "查看应用权限、系统访问和高级设备能力的当前状态",
                        icon = Icons.Default.Security,
                        iconTone = KiyoriSemanticTone.GREEN,
                        action = KiyoriMoreFeaturesSettingsAction.OPEN_PERMISSIONS,
                    ),
                    KiyoriMoreFeaturesSettingsEntrySpec(
                        title = "存储与路径",
                        description = "管理工作区、下载、主动导出和 AI 工具生成文件的位置",
                        icon = Icons.Default.Folder,
                        iconTone = KiyoriSemanticTone.PURPLE,
                        action = KiyoriMoreFeaturesSettingsAction.OPEN_STORAGE_PATHS,
                    ),
                    KiyoriMoreFeaturesSettingsEntrySpec(
                        title = "网络代理",
                        description = "代理订阅、策略组与路由规则",
                        icon = Icons.Default.VpnKey,
                        iconTone = KiyoriSemanticTone.CYAN,
                        action = KiyoriMoreFeaturesSettingsAction.OPEN_NETWORK_PROXY,
                    ),
                    KiyoriMoreFeaturesSettingsEntrySpec(
                        title = "日志控制台",
                        description = "集中查看、筛选与导出应用、扩展及阅读诊断日志",
                        icon = Icons.Default.BugReport,
                        iconTone = KiyoriSemanticTone.CYAN,
                        action = KiyoriMoreFeaturesSettingsAction.OPEN_LOG_CONSOLE,
                    ),
                ),
        ),
        KiyoriMoreFeaturesSettingsGroupSpec(
            title = "开源与法律",
            description = "了解 Kiyori 的开源组成、使用规则和数据处理方式",
            entries =
                listOf(
                    KiyoriMoreFeaturesSettingsEntrySpec(
                        title = "开源协议",
                        description = "组件、许可证与项目来源",
                        icon = Icons.Default.Code,
                        iconTone = KiyoriSemanticTone.ORANGE,
                        action = KiyoriMoreFeaturesSettingsAction.OPEN_OPEN_SOURCE,
                    ),
                    KiyoriMoreFeaturesSettingsEntrySpec(
                        title = "用户协议",
                        description = "服务边界、使用规则与责任",
                        icon = Icons.Default.Description,
                        iconTone = KiyoriSemanticTone.BLUE,
                        action = KiyoriMoreFeaturesSettingsAction.OPEN_USER_AGREEMENT,
                    ),
                    KiyoriMoreFeaturesSettingsEntrySpec(
                        title = "隐私政策",
                        description = "数据处理、权限用途与删除方式",
                        icon = Icons.Default.PrivacyTip,
                        iconTone = KiyoriSemanticTone.PURPLE,
                        action = KiyoriMoreFeaturesSettingsAction.OPEN_PRIVACY_POLICY,
                    ),
                ),
        ),
        KiyoriMoreFeaturesSettingsGroupSpec(
            title = "使用引导",
            description = "回顾功能入口与使用方式，按自己的节奏重新了解 Kiyori",
            entries =
                listOf(
                    KiyoriMoreFeaturesSettingsEntrySpec(
                        title = "重新查看首次引导",
                        description = "从第一页回顾功能；保留已有数据与授权",
                        icon = Icons.Default.AutoAwesome,
                        iconTone = KiyoriSemanticTone.BLUE,
                        action = KiyoriMoreFeaturesSettingsAction.OPEN_ONBOARDING_REVIEW,
                    ),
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
    KiyoriCollapsingSettingsPage(
        title = KIYORI_MORE_FEATURES_SETTINGS_PAGE_TITLE,
        onBack = onBack,
        modifier = modifier,
    ) {
        items(
            items = kiyoriMoreFeaturesSettingsGroups,
            key = KiyoriMoreFeaturesSettingsGroupSpec::title,
        ) { group ->
            KiyoriSettingsGroupSection(
                title = group.title,
                description = "",
            ) {
                group.entries.forEachIndexed { index, entry ->
                    KiyoriSettingsRow(
                        title = entry.title,
                        description = entry.description,
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = entry.icon,
                        iconTone = entry.iconTone,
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
