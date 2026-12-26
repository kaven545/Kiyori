package com.kiyori.app.ai.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.ui.features.packages.market.ArtifactPublishClusterContext
import com.ai.assistance.operit.ui.features.packages.market.PublishArtifactType
import com.kiyori.app.ai.PendingChatDraftHandler
import com.kiyori.app.ai.navigation.AppRouterGateway
import com.kiyori.app.ai.shell.AgentSettingsPage
import com.kiyori.app.ai.shell.AntigravityAccountPage
import com.kiyori.app.ai.shell.BangumiAccountScreen
import com.kiyori.app.ai.shell.BilibiliAccountScreen
import com.kiyori.app.ai.shell.ChatGptAccountDetailPage
import com.kiyori.app.ai.shell.CodexAccountDetailPage
import com.kiyori.app.ai.shell.CodexAccountsPage
import com.kiyori.app.ai.shell.CodexSettingsPage
import com.kiyori.app.ai.shell.DeepSeekAccountDetailPage
import com.kiyori.app.ai.shell.DoubaoAccountScreen
import com.kiyori.app.ai.shell.DshRuntimePage
import com.kiyori.app.ai.shell.EngineManagementPage
import com.kiyori.app.ai.shell.KiyoriAccountAccessPage
import com.kiyori.app.ai.shell.KiyoriAccountCenterAction
import com.kiyori.app.ai.shell.KiyoriAccountConnectionsSettingsPage
import com.kiyori.app.ai.shell.KiyoriAccountDetailPage
import com.kiyori.app.ai.shell.KiyoriAccountSecurityPage
import com.kiyori.app.ai.shell.KiyoriRuntimePage
import com.kiyori.app.ai.shell.KiyoriAppearanceSettingsAction
import com.kiyori.app.ai.shell.KiyoriAppearanceSettingsPage
import com.kiyori.app.ai.shell.KiyoriAvatarSettingsPage
import com.kiyori.app.ai.shell.KiyoriDataSettingsAction
import com.kiyori.app.ai.shell.KiyoriDataSettingsPage
import com.kiyori.ui.components.settings.KiyoriSpotFocusScope
import com.kiyori.app.ai.shell.KiyoriTerminalSettingsHost
import com.kiyori.app.ai.shell.KiyoriTerminalSetupHost
import com.kiyori.app.ai.shell.KiyoriVoiceWakeupSettingsPage
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsDetail
import com.kiyori.feature.about.screens.AboutScreen
import com.kiyori.feature.agreement.screens.KiyoriLegalDocumentsScreen
import com.kiyori.feature.chat.screens.AIChatScreen
import com.kiyori.feature.demo.screens.ShizukuDemoScreen
import com.kiyori.feature.extensions.market.MarketStatsType
import com.kiyori.feature.extensions.market.PluginCreationIntent
import com.kiyori.feature.extensions.screens.ArtifactPublishScreen
import com.kiyori.feature.extensions.screens.MarketHomeTab
import com.kiyori.feature.extensions.screens.EngineToolConnectionPage
import com.kiyori.feature.extensions.screens.PackageManagerScreen
import com.kiyori.feature.extensions.screens.RepoMarketPublishScreen
import com.kiyori.feature.extensions.screens.UnifiedMarketAuthorScreen
import com.kiyori.feature.extensions.screens.UnifiedMarketCategoryScreen
import com.kiyori.feature.extensions.screens.UnifiedMarketDetailEntryScreen
import com.kiyori.feature.extensions.screens.UnifiedMarketManageScreen
import com.kiyori.feature.extensions.screens.UnifiedMarketNotificationsScreen
import com.kiyori.feature.extensions.screens.UnifiedMarketScreen
import com.kiyori.feature.extensions.screens.marketCategoryLabel
import com.kiyori.feature.extensions.screens.toArtifactPublishClusterContext
import com.kiyori.feature.help.screens.HelpScreen
import com.kiyori.feature.knowledge.screens.MemoryScreen
import com.kiyori.feature.settings.screens.AgentInteractionSettingsScreen
import com.kiyori.feature.settings.screens.AgentNotificationSettingsScreen
import com.kiyori.feature.settings.screens.AgentPersonalizationScreen
import com.kiyori.feature.settings.screens.ArtifactStorageSettingsScreen
import com.kiyori.feature.settings.screens.ChatBackgroundSettingsScreen
import com.kiyori.feature.settings.screens.ChatBackupSettingsScreen
import com.kiyori.feature.settings.screens.ChatChromeSettingsScreen
import com.kiyori.feature.settings.screens.ChatHistorySettingsScreen
import com.kiyori.feature.settings.screens.ChatStyleSettingsScreen
import com.kiyori.feature.settings.screens.ContextSummarySettingsScreen
import com.kiyori.feature.settings.screens.EnvironmentVariablesScreen
import com.kiyori.feature.settings.screens.ExternalHttpChatSettingsScreen
import com.kiyori.feature.settings.screens.FunctionalConfigScreen
import com.kiyori.feature.settings.screens.GitHubAccountScreen
import com.kiyori.feature.settings.screens.GlobalFontSettingsScreen
import com.kiyori.feature.settings.screens.LanguageSettingsScreen
import com.kiyori.feature.settings.screens.LayoutAdjustmentSettingsScreen
import com.kiyori.feature.settings.screens.MemorySettingsScreen
import com.kiyori.feature.settings.screens.MnnModelDownloadScreen
import com.kiyori.feature.settings.screens.ModelConfigScreen
import com.kiyori.feature.settings.screens.ModelPromptsSettingsScreen
import com.kiyori.feature.settings.screens.ScreenControlSettingsScreen
import com.kiyori.feature.settings.screens.SpeechServicesSettingsScreen
import com.kiyori.feature.settings.screens.SubagentSettingsScreen
import com.kiyori.integration.ai.navigation.SpeechToTextSettingsRoute
import com.kiyori.feature.settings.screens.TagMarketScreen
import com.kiyori.feature.settings.screens.TokenUsageStatisticsScreen
import com.kiyori.feature.settings.screens.ToolPermissionSettingsScreen
import com.kiyori.feature.settings.screens.UserPreferencesSettingsScreen
import com.kiyori.feature.token.TokenConfigWebViewScreen
import com.kiyori.feature.toolbox.screens.AppPermissionsToolScreen
import com.kiyori.integration.anima.AnimaGenerationRoute
import com.kiyori.feature.toolbox.screens.DefaultAssistantGuideToolScreen
import com.kiyori.feature.toolbox.screens.FileManagerToolScreen
import com.kiyori.feature.toolbox.screens.LogcatToolScreen
import com.kiyori.feature.toolbox.screens.ProcessLimitRemoverToolScreen
import com.kiyori.feature.toolbox.screens.ShellExecutorToolScreen
import com.kiyori.feature.toolbox.screens.StreamMarkdownDemoScreen
import com.kiyori.feature.toolbox.screens.TerminalToolScreen
import com.kiyori.feature.toolbox.screens.UIDebuggerToolScreen
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.FFmpegToolboxScreen
import com.kiyori.feature.toolbox.screens.questionbank.ui.QuestionBankScreen
import com.kiyori.feature.toolbox.screens.htmlpackager.HtmlPackagerScreen
import com.kiyori.feature.toolbox.screens.speechtotext.SpeechToTextToolScreen
import com.kiyori.feature.toolbox.screens.sqlviewer.SqlViewerToolScreen
import com.kiyori.feature.toolbox.screens.texttospeech.TextToSpeechToolScreen
import com.kiyori.feature.toolbox.screens.tooltester.ToolTesterScreen
import com.kiyori.feature.workflows.screens.WorkflowDetailScreen
import com.kiyori.feature.workflows.screens.WorkflowListScreen
import com.kiyori.ui.common.NavItem
import com.kiyori.ui.common.composedsl.ToolPkgComposeDslToolScreen

// 路由配置类
typealias ScreenNavigationHandler = (Screen) -> Unit

// 重构的Screen类，添加了路由相关属性和内容渲染函数
sealed class Screen(
        // 对应的导航项，仅用于侧边栏高亮归属。
        // 它不再承担“这个 nav item 默认打开哪个页面”的职责。
        open val navItem: NavItem? = null,
        // 屏幕标题资源ID
        open val titleRes: Int? = null,
        // 是否参与 AppContent 的跨页淡入淡出。
        // 某些包含实时渲染视图的页面在转场中保留上一页会产生明显残影。
        open val participatesInCrossfadeTransition: Boolean = true,
        open val keepAlive: Boolean = false,
        // Kiyori 设置根自己绘制与文件下载器一致的折叠标题，避免 AppContent 再叠加一层顶栏。
        open val usesEmbeddedSettingsTopBar: Boolean = false,
) {
    open fun stableScreenKey(): String? = null

    // 屏幕内容渲染函数
    @Composable
    open fun Content(
            navController: NavController,
            navigateTo: ScreenNavigationHandler,
            onGoBack: () -> Unit,
            hasBackgroundImage: Boolean,
            onLoading: (Boolean) -> Unit,
            onError: (String) -> Unit,
            onGestureConsumed: (Boolean) -> Unit
    ) {
        // 子类实现具体内容
    }

    // Main screens (primary)
    data object AiChat : Screen(navItem = NavItem.AiChat) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            AIChatScreen(
                    padding = PaddingValues(0.dp),
                    viewModel = null,
                    isFloatingMode = false,
                    hasBackgroundImage = hasBackgroundImage,
                    onNavigateToSettings = { navigateTo(Settings) },
                    onNavigateToUserPreferences = { navigateTo(UserPreferencesSettings) },
                    onNavigateToModelConfig = { navigateTo(ModelConfig) },
                    onNavigateToModelPrompts = { navigateTo(ModelPromptsSettings) },
                    onNavigateToPackageManager = { navigateTo(Packages) },
                    onLoading = onLoading,
                    onError = onError,
                    onGestureConsumed = onGestureConsumed
            )
        }
    }

    data object ImageEditor : Screen(navItem = NavItem.Toolbox, titleRes = R.string.image_editor_title, usesEmbeddedSettingsTopBar = true) {
        @Composable
        override fun Content(navController: NavController, navigateTo: ScreenNavigationHandler, onGoBack: () -> Unit,
            hasBackgroundImage: Boolean, onLoading: (Boolean) -> Unit, onError: (String) -> Unit, onGestureConsumed: (Boolean) -> Unit) {
            com.kiyori.integration.imageprocessing.ImageEditorRoute(onBack = onGoBack)
        }
    }
    data object ImageStitch : Screen(navItem = NavItem.Toolbox, titleRes = R.string.image_stitch_title, usesEmbeddedSettingsTopBar = true) {
        @Composable
        override fun Content(navController: NavController, navigateTo: ScreenNavigationHandler, onGoBack: () -> Unit,
            hasBackgroundImage: Boolean, onLoading: (Boolean) -> Unit, onError: (String) -> Unit, onGestureConsumed: (Boolean) -> Unit) {
            com.kiyori.integration.imageprocessing.ImageStitchRoute(onBack = onGoBack)
        }
    }
    data object ImageCompress : Screen(navItem = NavItem.Toolbox, titleRes = R.string.image_compress_title, usesEmbeddedSettingsTopBar = true) {
        @Composable
        override fun Content(navController: NavController, navigateTo: ScreenNavigationHandler, onGoBack: () -> Unit,
            hasBackgroundImage: Boolean, onLoading: (Boolean) -> Unit, onError: (String) -> Unit, onGestureConsumed: (Boolean) -> Unit) {
            com.kiyori.integration.imageprocessing.ImageShrinkRoute(onBack = onGoBack)
        }
    }
    data object ImageUpscale : Screen(navItem = NavItem.Toolbox, titleRes = R.string.image_upscale_title, usesEmbeddedSettingsTopBar = true) {
        @Composable
        override fun Content(navController: NavController, navigateTo: ScreenNavigationHandler, onGoBack: () -> Unit,
            hasBackgroundImage: Boolean, onLoading: (Boolean) -> Unit, onError: (String) -> Unit, onGestureConsumed: (Boolean) -> Unit) {
            com.kiyori.integration.imageprocessing.ImageEnlargeRoute(onBack = onGoBack)
        }
    }

    data object AnimaLocalGeneration : Screen(titleRes = R.string.anima_title, usesEmbeddedSettingsTopBar = true) {
        @Composable
        override fun Content(navController: NavController, navigateTo: ScreenNavigationHandler, onGoBack: () -> Unit,
            hasBackgroundImage: Boolean, onLoading: (Boolean) -> Unit, onError: (String) -> Unit, onGestureConsumed: (Boolean) -> Unit) {
            AnimaGenerationRoute(onBack = onGoBack)
        }
    }

    data object MemoryBase : Screen(navItem = NavItem.MemoryBase, titleRes = R.string.screen_title_memory_base) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            MemoryScreen()
        }
    }

    data object Packages : Screen(navItem = NavItem.Packages) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            val context = LocalContext.current
            PackageManagerScreen(
                onNavigateToMCPMarket = { navigateTo(Market(MarketHomeTab.ALL)) },
                onNavigateToSkillMarket = { navigateTo(Market(MarketHomeTab.ALL)) },
                onNavigateToArtifactMarket = { type ->
                    navigateTo(Market(initialTab = MarketHomeTab.ALL, initialArtifactType = type))
                },
                onStartPluginCreation = { intent ->
                    PendingChatDraftHandler.setPendingDraft(intent.toPrompt(context), source = "plugin_creation")
                    navigateTo(AiChat)
                },
                onOpenToolPkgPluginConfig = { containerPackageName, uiModuleId, title, keepAlive ->
                    navigateTo(
                        ToolPkgPluginConfig(
                            containerPackageName = containerPackageName,
                            uiModuleId = uiModuleId,
                            title = title,
                            keepAlive = keepAlive
                        )
                    )
                },
                onOpenEngineToolConnections = { navigateTo(EngineToolConnection) },
                onOpenAntigravityTools = { navigateTo(AntigravityToolConnection) },
            )
        }
    }

    data class Market(
        val initialTab: MarketHomeTab = MarketHomeTab.ALL,
        val initialArtifactType: PublishArtifactType? = null
    ) :
            Screen(navItem = NavItem.Packages, titleRes = R.string.screen_title_market) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            UnifiedMarketScreen(
                initialTab = initialTab,
                initialArtifactType = initialArtifactType,
                onNavigateToArtifactPublish = { navigateTo(ArtifactPublish) },
                onNavigateToRepoPublish = { type -> navigateTo(RepoPublish(type)) },
                onNavigateToMarketManage = { navigateTo(MarketManage) },
                onNavigateToDetail = { issue ->
                    navigateTo(MarketEntryDetail(issue))
                },
                onNavigateToCategory = { categoryId ->
                    navigateTo(MarketCategory(categoryId))
                },
                onNavigateToNotifications = {
                    navigateTo(MarketNotifications)
                }
            )
        }
    }

    data class MarketCategory(val categoryId: String) :
            Screen(navItem = NavItem.Packages) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            UnifiedMarketCategoryScreen(
                categoryId = categoryId,
                onNavigateToArtifactDetail = { issue ->
                    navigateTo(MarketEntryDetail(issue))
                },
                onNavigateToSkillDetail = { issue ->
                    navigateTo(MarketEntryDetail(issue))
                },
                onNavigateToMcpDetail = { issue ->
                    navigateTo(MarketEntryDetail(issue))
                }
            )
        }

        @Composable
        override fun getTitle(): String = marketCategoryLabel(categoryId)
    }

    data object MarketNotifications :
            Screen(navItem = NavItem.Packages, titleRes = R.string.market_notifications_title) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            UnifiedMarketNotificationsScreen(onNavigateToDetail = { navigateTo(MarketEntryDetail(it)) })
        }
    }

    data class MarketEntryDetail(
        val entry: com.ai.assistance.operit.data.api.MarketV2Entry,
        val fromManage: Boolean = false
    ) : Screen(navItem = NavItem.Packages) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            UnifiedMarketDetailEntryScreen(
                initialEntry = entry,
                fromManage = fromManage,
                onNavigateBack = onGoBack,
                onPublishNewVersion = { target ->
                    when (target.type.lowercase()) {
                        "script", "package" -> navigateTo(ArtifactContinuePublish(target.toArtifactPublishClusterContext()))
                        "skill" -> navigateTo(RepoPublishVersion(MarketStatsType.SKILL, target))
                        "mcp" -> navigateTo(RepoPublishVersion(MarketStatsType.MCP, target))
                    }
                },
                onNavigateToAuthor = { authorId, authorLogin, authorAvatarUrl ->
                    navigateTo(
                        MarketAuthor(
                            authorId = authorId,
                            authorLogin = authorLogin,
                            authorAvatarUrl = authorAvatarUrl
                        )
                    )
                }
            )
        }
    }

    data class MarketAuthor(
        val authorId: String,
        val authorLogin: String,
        val authorAvatarUrl: String
    ) : Screen(navItem = NavItem.Packages) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            UnifiedMarketAuthorScreen(
                authorId = authorId,
                authorLogin = authorLogin,
                authorAvatarUrl = authorAvatarUrl,
                onNavigateToDetail = { issue ->
                    navigateTo(MarketEntryDetail(issue))
                }
            )
        }

        @Composable
        override fun getTitle(): String =
            authorLogin.ifBlank { authorId.removePrefix("gh_") }
    }

    data object MarketManage : Screen(navItem = NavItem.Packages, titleRes = R.string.market_section_manage) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            UnifiedMarketManageScreen(
                onNavigateToEditArtifact = { issue ->
                    navigateTo(ArtifactEdit(issue))
                },
                onNavigateToEditRepo = { type, issue ->
                    navigateTo(RepoEdit(type, issue))
                },
                onNavigateToPublishArtifactVersion = { issue, canEditEntry ->
                    navigateTo(
                        ArtifactContinuePublish(
                            issue.toArtifactPublishClusterContext(canEditEntry)
                        )
                    )
                },
                onNavigateToPublishRepoVersion = { type, issue, canEditEntry ->
                    navigateTo(RepoPublishVersion(type, issue, canEditEntry))
                },
                onNavigateToPublishArtifact = { navigateTo(ArtifactPublish) },
                onNavigateToPublishRepo = { type -> navigateTo(RepoPublish(type)) },
                onNavigateToDetail = { issue ->
                    navigateTo(MarketEntryDetail(issue, fromManage = true))
                }
            )
        }
    }

    data object ArtifactPublish : Screen(navItem = NavItem.Packages, titleRes = R.string.screen_title_artifact_publish) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ArtifactPublishScreen(onNavigateBack = onGoBack)
        }
    }

    data class ArtifactContinuePublish(
        val publishContext: ArtifactPublishClusterContext
    ) : Screen(navItem = NavItem.Packages, titleRes = R.string.screen_title_artifact_publish) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ArtifactPublishScreen(
                onNavigateBack = onGoBack,
                publishContext = publishContext
            )
        }
    }

    data class ArtifactEdit(val editingEntry: com.ai.assistance.operit.data.api.MarketV2Entry) :
            Screen(navItem = NavItem.Packages, titleRes = R.string.screen_title_artifact_publish) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ArtifactPublishScreen(
                onNavigateBack = onGoBack,
                editingEntry = editingEntry
            )
        }
    }

    data class RepoPublish(val type: MarketStatsType) : Screen(navItem = NavItem.Packages) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            RepoMarketPublishScreen(
                type = type,
                onNavigateBack = onGoBack
            )
        }

        @Composable
        override fun getTitle(): String {
            return stringResource(
                if (type == MarketStatsType.SKILL) {
                    R.string.screen_title_skill_publish
                } else {
                    R.string.screen_title_mcp_publish
                }
            )
        }
    }

    data class RepoEdit(
        val type: MarketStatsType,
        val editingEntry: com.ai.assistance.operit.data.api.MarketV2Entry
    ) : Screen(navItem = NavItem.Packages) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            RepoMarketPublishScreen(
                type = type,
                onNavigateBack = onGoBack,
                editingEntry = editingEntry
            )
        }

        @Composable
        override fun getTitle(): String {
            return stringResource(
                if (type == MarketStatsType.SKILL) {
                    R.string.screen_title_skill_publish
                } else {
                    R.string.screen_title_mcp_publish
                }
            )
        }
    }

    data class RepoPublishVersion(
        val type: MarketStatsType,
        val editingEntry: com.ai.assistance.operit.data.api.MarketV2Entry,
        val canEditEntry: Boolean = false
    ) : Screen(navItem = NavItem.Packages) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            RepoMarketPublishScreen(
                type = type,
                onNavigateBack = onGoBack,
                editingEntry = editingEntry,
                publishVersionOnly = true,
                canEditEntry = canEditEntry
            )
        }

        @Composable
        override fun getTitle(): String {
            return stringResource(R.string.market_publish_new_version)
        }
    }

    data object Toolbox : Screen(navItem = NavItem.Toolbox) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            // 兼容路由由 KiyoriApp 重定向到 Shell 的统一工具箱。
        }
    }


    data object ShizukuCommands : Screen(navItem = NavItem.ShizukuCommands) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ShizukuDemoScreen(navigateTo = navigateTo)
        }
    }

    data object Settings :
            Screen(
                navItem = NavItem.Settings,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            AgentSettingsPage(
                onOpenDetail = { detail, anchor ->
                    navigateTo(resolveKiyoriSettingsDetailScreen(detail, anchor))
                },
                onOpenGlobalAppearance = { navigateTo(AppearanceSettings) },
            )
        }
    }

    data class AgentSettingsAnchored(
            val anchor: KiyoriSettingsAnchor = KiyoriSettingsAnchor.AGENT_APPEARANCE_GROUP,
    ) :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.agent_settings_title,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            AgentSettingsPage(
                onOpenDetail = { detail, nextAnchor ->
                    navigateTo(resolveKiyoriSettingsDetailScreen(detail, nextAnchor))
                },
                onOpenGlobalAppearance = { onGoBack() },
                initialAnchor = anchor,
            )
        }
    }

    data object ArtifactStorageSettings :
            Screen(
                navItem = NavItem.Settings,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ArtifactStorageSettingsScreen(onBackPressed = onGoBack)
        }
    }

    data object AccountConnectionsSettings :
            Screen(
                navItem = NavItem.Settings,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            KiyoriAccountConnectionsSettingsPage(
                onAction = { action ->
                    navigateTo(
                        when (action) {
                            KiyoriAccountCenterAction.OPEN_KIYORI -> KiyoriAccountDetail
                            KiyoriAccountCenterAction.OPEN_CODEX -> CodexAccounts
                            KiyoriAccountCenterAction.OPEN_ANTIGRAVITY -> AntigravityAccount
                            KiyoriAccountCenterAction.OPEN_DEEPSEEK -> DeepSeekAccount
                            KiyoriAccountCenterAction.OPEN_DOUBAO -> DoubaoAccount
                            KiyoriAccountCenterAction.OPEN_GITHUB -> GitHubAccount
                            KiyoriAccountCenterAction.OPEN_BILIBILI -> BilibiliAccount
                            KiyoriAccountCenterAction.OPEN_BANGUMI -> BangumiAccount
                        },
                    )
                },
            )
        }
    }

    data object KiyoriAccountDetail :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.kiyori_account_title,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            KiyoriAccountDetailPage(
                onOpenAccess = { navigateTo(KiyoriAccountAccess) },
                onOpenSecurity = { navigateTo(KiyoriAccountSecurity) },
            )
        }
    }

    data object CodexAccounts :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.kiyori_account_settings_title,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            CodexAccountsPage(
                onDetail = { navigateTo(CodexAccountDetail(it)) },
                onSettings = { navigateTo(CodexSettings) },
                onOpenLegacyChatGpt = { navigateTo(ChatGptAccount) },
            )
        }
    }

    data class CodexAccountDetail(val partitionId: String) :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.kiyori_account_settings_title,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            CodexAccountDetailPage(partitionId, onRemoved = onGoBack)
        }
    }

    data object AntigravityAccount :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.kiyori_account_settings_title,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            AntigravityAccountPage { navigateTo(AntigravityToolConnection) }
        }
    }

    data class AntigravityAccountAnchored(
            val anchor: KiyoriSettingsAnchor = KiyoriSettingsAnchor.ANTIGRAVITY_MODELS,
    ) :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.kiyori_account_settings_title,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            AntigravityAccountPage(
                initialAnchor = anchor,
                onTools = { navigateTo(AntigravityToolConnection) },
            )
        }
    }

    data object ChatGptAccount :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.kiyori_account_provider_chatgpt,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ChatGptAccountDetailPage()
        }
    }

    data object DeepSeekAccount :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.kiyori_account_provider_deepseek,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            DeepSeekAccountDetailPage(
                onOpenModelConfig = { navigateTo(ModelConfig) },
                onOpenDshRuntime = { navigateTo(DshRuntime) },
            )
        }
    }

    data object EngineManagement :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.kiyori_engines_title,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            EngineManagementPage(
                onOpenAccounts = { navigateTo(CodexAccounts) },
                onOpenToolPermissions = { navigateTo(ToolPermission) },
                onOpenKiyoriRuntime = { navigateTo(KiyoriRuntime) },
                onOpenCodexSettings = { navigateTo(CodexSettings) },
                onOpenAntigravity = { navigateTo(AntigravityAccount) },
                onOpenDshRuntime = { navigateTo(DshRuntime) },
                onOpenDeepSeekAccount = { navigateTo(DeepSeekAccount) },
            )
        }
    }

    data object KiyoriRuntime :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.kiyori_engines_kiyori_name,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            KiyoriRuntimePage(
                onOpenModelConfig = { navigateTo(ModelConfig) },
                onOpenFunctionalConfig = { functionType ->
                    if (functionType != null) {
                        navigateTo(FunctionalConfigAnchored(functionType))
                    } else {
                        navigateTo(FunctionalConfig)
                    }
                },
                onOpenContextSummary = { section ->
                    if (section == 0) {
                        navigateTo(ContextSummarySettings)
                    } else {
                        navigateTo(ContextSummarySettingsAnchored(section))
                    }
                },
                onOpenChatGptAccount = { navigateTo(ChatGptAccount) },
            )
        }
    }

    data class KiyoriRuntimeAnchored(
            val anchor: KiyoriSettingsAnchor = KiyoriSettingsAnchor.KIYORI_REQUEST_LIMIT,
    ) :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.kiyori_engines_kiyori_name,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            KiyoriRuntimePage(
                onOpenModelConfig = { navigateTo(ModelConfig) },
                onOpenFunctionalConfig = { functionType ->
                    if (functionType != null) {
                        navigateTo(FunctionalConfigAnchored(functionType))
                    } else {
                        navigateTo(FunctionalConfig)
                    }
                },
                onOpenContextSummary = { section ->
                    if (section == 0) {
                        navigateTo(ContextSummarySettings)
                    } else {
                        navigateTo(ContextSummarySettingsAnchored(section))
                    }
                },
                onOpenChatGptAccount = { navigateTo(ChatGptAccount) },
                initialAnchor = anchor,
            )
        }
    }

    data object DshRuntime :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.kiyori_account_provider_deepseek,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            DshRuntimePage(
                onOpenDeepSeekAccount = { navigateTo(DeepSeekAccount) },
            )
        }
    }

    data object CodexSettings :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.ex_settings,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            CodexSettingsPage(
                onOpenAccounts = { navigateTo(CodexAccounts) },
                onOpenToolPermissions = { navigateTo(ToolPermission) },
                onOpenEngineToolConnections = { navigateTo(EngineToolConnection) },
            )
        }
    }

    data object EngineToolConnection :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.codex_connection_title,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            EngineToolConnectionPage(
                onOpenAccount = { navigateTo(CodexAccounts) },
                onOpenToolPermissions = { navigateTo(ToolPermission) },
            )
        }
    }

    data object AntigravityToolConnection :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.antigravity_connection_title,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            EngineToolConnectionPage(
                antigravity = true,
                onOpenAccount = { navigateTo(AntigravityAccount) },
                onOpenToolPermissions = { navigateTo(ToolPermission) },
            )
        }
    }

    data object KiyoriAccountAccess :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.kiyori_account_access_group,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            KiyoriAccountAccessPage(
                onOpenKiyoriAccountDetail = { navigateTo(KiyoriAccountDetail) },
            )
        }
    }

    data object KiyoriAccountSecurity :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.kiyori_account_security_group,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            KiyoriAccountSecurityPage(
                onOpenKiyoriAccountDetail = { navigateTo(KiyoriAccountDetail) },
            )
        }
    }

    data object BilibiliAccount :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.kiyori_account_provider_bilibili,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            BilibiliAccountScreen(onBackPressed = onGoBack)
        }
    }

    data object DoubaoAccount :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.kiyori_account_provider_doubao,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            DoubaoAccountScreen(onBackPressed = onGoBack)
        }
    }

    data object BangumiAccount :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.kiyori_account_provider_bangumi,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            BangumiAccountScreen(onBackPressed = onGoBack)
        }
    }

    data object AppearanceSettings :
            Screen(
                navItem = NavItem.Settings,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            KiyoriAppearanceSettingsPage(
                onAction = { action ->
                    navigateTo(
                        when (action) {
                            KiyoriAppearanceSettingsAction.OPEN_GLOBAL_FONT -> GlobalFontSettings
                            KiyoriAppearanceSettingsAction.OPEN_LANGUAGE -> LanguageSettings
                            KiyoriAppearanceSettingsAction.OPEN_CHAT_APPEARANCE ->
                                AgentSettingsAnchored(KiyoriSettingsAnchor.AGENT_APPEARANCE_GROUP)
                        },
                    )
                },
            )
        }
    }

    data class AppearanceSettingsAnchored(
            val anchor: KiyoriSettingsAnchor = KiyoriSettingsAnchor.APPEARANCE_THEME,
    ) :
            Screen(
                navItem = NavItem.Settings,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            KiyoriSpotFocusScope(targetAnchor = anchor) {
                KiyoriAppearanceSettingsPage(
                    onAction = { action ->
                        navigateTo(
                            when (action) {
                                KiyoriAppearanceSettingsAction.OPEN_GLOBAL_FONT -> GlobalFontSettings
                                KiyoriAppearanceSettingsAction.OPEN_LANGUAGE -> LanguageSettings
                                KiyoriAppearanceSettingsAction.OPEN_CHAT_APPEARANCE ->
                                    AgentSettingsAnchored(KiyoriSettingsAnchor.AGENT_APPEARANCE_GROUP)
                            },
                        )
                    },
                )
            }
        }
    }

    data object DataManagementSettings :
            Screen(
                navItem = NavItem.Settings,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            KiyoriDataSettingsPage(
                onAction = { action ->
                    navigateTo(
                        when (action) {
                            KiyoriDataSettingsAction.OPEN_BACKUP -> ChatBackupSettings
                            KiyoriDataSettingsAction.OPEN_CHAT_HISTORY -> ChatHistorySettings
                        },
                    )
                },
            )
        }
    }

    data object GitHubAccount :
        Screen(
            navItem = NavItem.Settings,
            titleRes = R.string.github_account,
            participatesInCrossfadeTransition = false,
            usesEmbeddedSettingsTopBar = true,
        ) {
        @Composable
        override fun Content(
            navController: NavController,
            navigateTo: ScreenNavigationHandler,
            onGoBack: () -> Unit,
            hasBackgroundImage: Boolean,
            onLoading: (Boolean) -> Unit,
            onError: (String) -> Unit,
            onGestureConsumed: (Boolean) -> Unit
        ) {
            GitHubAccountScreen(onBackPressed = onGoBack)
        }
    }

    data object Help : Screen(navItem = NavItem.Help) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            HelpScreen(onBackPressed = onGoBack)
        }
    }

    data object About : Screen(navItem = NavItem.About) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            AboutScreen()
        }
    }

    data object Agreement : Screen(navItem = NavItem.Agreement) {
        @Composable
        override fun Content(
            navController: NavController,
            navigateTo: ScreenNavigationHandler,
            onGoBack: () -> Unit,
            hasBackgroundImage: Boolean,
            onLoading: (Boolean) -> Unit,
            onError: (String) -> Unit,
            onGestureConsumed: (Boolean) -> Unit
        ) {
            KiyoriLegalDocumentsScreen(
                    onBack = onGoBack
            )
        }
    }

    data object AvatarSettings :
            Screen(
                    navItem = NavItem.Settings,
                    titleRes = R.string.kiyori_avatar_settings_title,
                    participatesInCrossfadeTransition = false,
                    usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            KiyoriAvatarSettingsPage()
        }
    }

    data object VoiceWakeupSettings :
            Screen(
                    navItem = NavItem.Settings,
                    titleRes = R.string.kiyori_voice_wakeup_settings_title,
                    participatesInCrossfadeTransition = false,
                    usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            KiyoriVoiceWakeupSettingsPage(
                onOpenTtsSettings = { navigateTo(TextToSpeechSettings) },
                onOpenSttSettings = { navigateTo(SpeechToTextSettings) },
            )
        }
    }

    data object Workflow : Screen(navItem = NavItem.Workflow) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            WorkflowListScreen(
                onNavigateToDetail = { workflowId ->
                    navigateTo(WorkflowDetail(workflowId))
                }
            )
        }
    }

    data class WorkflowDetail(val workflowId: String) : Screen(navItem = NavItem.Workflow, titleRes = R.string.nav_workflow) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            WorkflowDetailScreen(
                workflowId = workflowId,
                onNavigateBack = onGoBack
            )
        }
    }

    data object TokenConfig : Screen(navItem = NavItem.TokenConfig) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            TokenConfigWebViewScreen(onNavigateBack = onGoBack)
        }
    }

    // Secondary screens - Settings
    data object ToolPermission :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.screen_title_tool_permissions,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ToolPermissionSettingsScreen(
                navigateBack = onGoBack,
                onOpenScreenControl = { navigateTo(ScreenControlSettings) },
            )
        }
    }

    data class ToolPermissionAnchored(
            val anchor: KiyoriSettingsAnchor = KiyoriSettingsAnchor.PERMISSION_ROOT,
    ) :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.screen_title_tool_permissions,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ToolPermissionSettingsScreen(
                navigateBack = onGoBack,
                onOpenScreenControl = { navigateTo(ScreenControlSettings) },
                initialAnchor = anchor,
            )
        }
    }

    data class AgentPersonalization(
            val anchor: KiyoriSettingsAnchor? = null,
    ) :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.agent_row_personalization,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            AgentPersonalizationScreen(
                onOpenUserProfileDoc = { navigateTo(UserPreferencesSettings) },
                onOpenWaifuMode = { navigateTo(WaifuModeSettings) },
                onOpenModelPrompts = { navigateTo(ModelPromptsSettings) },
                onOpenAvatar = { navigateTo(AvatarSettings) },
                initialAnchor = anchor,
            )
        }
    }

    data object ScreenControlSettings :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.agent_row_screen_control,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ScreenControlSettingsScreen(
                onOpenUiControllerModel = { navigateTo(FunctionalConfigAnchored(FunctionType.UI_CONTROLLER)) },
                onOpenUiDebugger = { navigateTo(UIDebugger) },
            )
        }
    }

    data class ScreenControlSettingsAnchored(
            val anchor: KiyoriSettingsAnchor = KiyoriSettingsAnchor.SCREEN_CONTROL_VIRTUAL_DISPLAY,
    ) :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.agent_row_screen_control,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ScreenControlSettingsScreen(
                onOpenUiControllerModel = { navigateTo(FunctionalConfigAnchored(FunctionType.UI_CONTROLLER)) },
                onOpenUiDebugger = { navigateTo(UIDebugger) },
                initialAnchor = anchor,
            )
        }
    }

    data object SubagentSettings :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.agent_row_subagent,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            SubagentSettingsScreen(onBackPressed = onGoBack)
        }
    }

    data class SubagentSettingsAnchored(
            val anchor: KiyoriSettingsAnchor = KiyoriSettingsAnchor.SUBAGENT_LIMITS,
    ) :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.agent_row_subagent,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            SubagentSettingsScreen(
                onBackPressed = onGoBack,
                initialAnchor = anchor,
            )
        }
    }

    data class MemorySettings(
            val anchor: KiyoriSettingsAnchor? = null,
    ) :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.agent_row_memory,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            MemorySettingsScreen(
                onOpenMemoryLibrary = { navigateTo(MemoryBase) },
                initialAnchor = anchor,
            )
        }
    }

    data class ExtensionsSettings(
            val openRunParams: Boolean = false,
    ) :
            Screen(
                navItem = NavItem.Packages,
                titleRes = R.string.agent_row_extensions,
                participatesInCrossfadeTransition = false,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            val context = LocalContext.current
            PackageManagerScreen(
                onNavigateToMCPMarket = { navigateTo(Market(MarketHomeTab.ALL)) },
                onNavigateToSkillMarket = { navigateTo(Market(MarketHomeTab.ALL)) },
                onNavigateToArtifactMarket = { type ->
                    navigateTo(Market(initialTab = MarketHomeTab.ALL, initialArtifactType = type))
                },
                onStartPluginCreation = { intent ->
                    PendingChatDraftHandler.setPendingDraft(intent.toPrompt(context), source = "plugin_creation")
                    navigateTo(AiChat)
                },
                onOpenToolPkgPluginConfig = { containerPackageName, uiModuleId, title, keepAlive ->
                    navigateTo(
                        ToolPkgPluginConfig(
                            containerPackageName = containerPackageName,
                            uiModuleId = uiModuleId,
                            title = title,
                            keepAlive = keepAlive,
                        )
                    )
                },
                onOpenEngineToolConnections = { navigateTo(EngineToolConnection) },
                onOpenAntigravityTools = { navigateTo(AntigravityToolConnection) },
                initialOpenRunParams = openRunParams,
            )
        }
    }

    data object TerminalSettings :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.agent_row_terminal,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            KiyoriTerminalSettingsHost(
                onBack = onGoBack,
                onOpenSetup = { navigateTo(TerminalSettingsSetup) },
            )
        }
    }

    data object TerminalSettingsSetup :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.agent_row_terminal,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            KiyoriTerminalSetupHost(
                onBack = onGoBack,
                onOpenSources = onGoBack,
            )
        }
    }

    data class EnvironmentVariablesSettings(
            val anchor: KiyoriSettingsAnchor? = null,
    ) :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.agent_row_env_vars,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            EnvironmentVariablesScreen(
                onOpenExtensions = { navigateTo(ExtensionsSettings()) },
                initialAnchor = anchor,
            )
        }
    }

    data object AgentInteractionSettings :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.agent_row_interaction,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            AgentInteractionSettingsScreen()
        }
    }

    data class AgentNotificationSettings(
            val anchor: KiyoriSettingsAnchor? = null,
    ) :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.agent_row_notify_bg,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            AgentNotificationSettingsScreen(initialAnchor = anchor)
        }
    }

    data object UserPreferencesSettings :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.screen_title_user_preferences_settings,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            UserPreferencesSettingsScreen(onNavigateBack = onGoBack)
        }
    }

    data object ModelConfig :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.screen_title_model_config,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ModelConfigScreen(
                onBackPressed = onGoBack,
                navigateToMnnModelDownload = { navigateTo(MnnModelDownload) }
            )
        }
    }

    data object TextToSpeechSettings :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.screen_title_text_to_speech,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            SpeechServicesSettingsScreen(
                onBackPressed = onGoBack,
                onNavigateToTextToSpeech = { navigateTo(TextToSpeech) }
            )
        }
    }

    data object SpeechToTextSettings :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.screen_title_speech_to_text,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            SpeechToTextSettingsRoute(onBack = onGoBack, onWorkbench = { navigateTo(SpeechToText) })
        }
    }
    
    data object ExternalHttpChatSettings :
        Screen(
            navItem = NavItem.Settings,
            titleRes = R.string.screen_title_external_http_chat_settings,
            participatesInCrossfadeTransition = false,
            usesEmbeddedSettingsTopBar = true,
        ) {
        @Composable
        override fun Content(
            navController: NavController,
            navigateTo: ScreenNavigationHandler,
            onGoBack: () -> Unit,
            hasBackgroundImage: Boolean,
            onLoading: (Boolean) -> Unit,
            onError: (String) -> Unit,
            onGestureConsumed: (Boolean) -> Unit
        ) {
            ExternalHttpChatSettingsScreen(onBackPressed = onGoBack)
        }
    }
    
    // MNN模型下载屏幕
    data object MnnModelDownload :
        Screen(
            navItem = NavItem.Settings,
            titleRes = R.string.screen_title_mnn_model_download,
            participatesInCrossfadeTransition = false,
            usesEmbeddedSettingsTopBar = true,
        ) {
        @Composable
        override fun Content(
            navController: NavController,
            navigateTo: ScreenNavigationHandler,
            onGoBack: () -> Unit,
            hasBackgroundImage: Boolean,
            onLoading: (Boolean) -> Unit,
            onError: (String) -> Unit,
            onGestureConsumed: (Boolean) -> Unit
        ) {
            MnnModelDownloadScreen(onBackPressed = onGoBack)
        }
    }
    
    // 新增：人设卡生成页面
    data object PersonaCardGeneration :
        Screen(
            navItem = NavItem.Settings,
            titleRes = R.string.screen_title_persona_card_generation,
            participatesInCrossfadeTransition = false,
            usesEmbeddedSettingsTopBar = true,
        ) {
        @Composable
        override fun Content(
            navController: NavController,
            navigateTo: ScreenNavigationHandler,
            onGoBack: () -> Unit,
            hasBackgroundImage: Boolean,
            onLoading: (Boolean) -> Unit,
            onError: (String) -> Unit,
            onGestureConsumed: (Boolean) -> Unit
        ) {
            com.kiyori.feature.settings.screens.PersonaCardGenerationScreen(
                onBackPressed = onGoBack,
                onNavigateToSettings = { navigateTo(Settings) },
                onNavigateToUserPreferences = { navigateTo(UserPreferencesSettings) },
                onNavigateToModelConfig = { navigateTo(ModelConfig) },
                onNavigateToModelPrompts = { navigateTo(ModelPromptsSettings) }
            )
        }
    }

    // 新增：Waifu模式设置页面
    data object WaifuModeSettings :
        Screen(
            navItem = NavItem.Settings,
            titleRes = R.string.screen_title_waifu_mode_settings,
            participatesInCrossfadeTransition = false,
            usesEmbeddedSettingsTopBar = true,
        ) {
        @Composable
        override fun Content(
            navController: NavController,
            navigateTo: ScreenNavigationHandler,
            onGoBack: () -> Unit,
            hasBackgroundImage: Boolean,
            onLoading: (Boolean) -> Unit,
            onError: (String) -> Unit,
            onGestureConsumed: (Boolean) -> Unit
        ) {
            com.kiyori.feature.settings.screens.WaifuModeSettingsScreen(
                onNavigateBack = onGoBack,
                onNavigateToCustomEmoji = { navigateTo(CustomEmojiManagement) }
            )
        }
    }
    
    // 自定义表情管理页面
    data object CustomEmojiManagement :
        Screen(
            navItem = NavItem.Settings,
            titleRes = R.string.manage_custom_emoji,
            participatesInCrossfadeTransition = false,
            usesEmbeddedSettingsTopBar = true,
        ) {
        @Composable
        override fun Content(
            navController: NavController,
            navigateTo: ScreenNavigationHandler,
            onGoBack: () -> Unit,
            hasBackgroundImage: Boolean,
            onLoading: (Boolean) -> Unit,
            onError: (String) -> Unit,
            onGestureConsumed: (Boolean) -> Unit
        ) {
            com.kiyori.feature.settings.screens.CustomEmojiManagementScreen(
                onNavigateBack = onGoBack
            )
        }
    }
    
    data object TagMarket :
        Screen(
            navItem = NavItem.Settings,
            titleRes = R.string.screen_title_tag_market,
            participatesInCrossfadeTransition = false,
            usesEmbeddedSettingsTopBar = true,
        ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            TagMarketScreen(onBackPressed = onGoBack)
        }
    }

    data object ModelPromptsSettings :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.screen_title_model_prompts_settings,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ModelPromptsSettingsScreen(
                onBackPressed = onGoBack,
                onNavigateToMarket = { navigateTo(TagMarket) },
                onNavigateToPersonaGeneration = { navigateTo(PersonaCardGeneration) },
                onNavigateToChatManagement = { navigateTo(ChatHistorySettings) }
            )
        }
    }

    data object FunctionalConfig :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.screen_title_functional_config,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            FunctionalConfigScreen(
                    onBackPressed = onGoBack,
                    onNavigateToModelConfig = { navigateTo(ModelConfig) }
            )
        }
    }

    data class FunctionalConfigAnchored(
            val initialFunctionType: FunctionType = FunctionType.CHAT,
    ) :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.screen_title_functional_config,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            FunctionalConfigScreen(
                onBackPressed = onGoBack,
                onNavigateToModelConfig = { navigateTo(ModelConfig) },
                initialFunctionType = initialFunctionType,
            )
        }
    }

    data class ChatStyleSettings(
            val anchor: KiyoriSettingsAnchor? = null,
    ) :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.agent_row_chat_style,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ChatStyleSettingsScreen(
                onBackPressed = onGoBack,
                initialAnchor = anchor,
            )
        }
    }

    data object ChatBackgroundSettings :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.agent_row_chat_background,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ChatBackgroundSettingsScreen(onBackPressed = onGoBack)
        }
    }

    data class ChatChromeSettings(
            val anchor: KiyoriSettingsAnchor? = null,
    ) :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.agent_row_chat_chrome,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ChatChromeSettingsScreen(
                onBackPressed = onGoBack,
                initialAnchor = anchor,
                onOpenInteraction = { navigateTo(AgentInteractionSettings) },
            )
        }
    }

    data object GlobalFontSettings :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.appearance_row_global_font,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            GlobalFontSettingsScreen(onBackPressed = onGoBack)
        }
    }

    data object LayoutAdjustmentSettings :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.screen_title_layout_adjustment,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            LayoutAdjustmentSettingsScreen(onNavigateBack = onGoBack)
        }
    }

    data object ChatHistorySettings :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.screen_title_chat_history_settings,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ChatHistorySettingsScreen(onBackPressed = onGoBack)
        }
    }

    data object ChatBackupSettings :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.screen_title_chat_backup_settings,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ChatBackupSettingsScreen(onBackPressed = onGoBack)
        }
    }

    data object LanguageSettings :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.screen_title_language_settings,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            LanguageSettingsScreen(onBackPressed = onGoBack)
        }
    }

    data object TokenUsageStatistics :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.settings_token_usage_stats,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            TokenUsageStatisticsScreen(onBackPressed = onGoBack)
        }
    }

    data object ContextSummarySettings :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.screen_title_context_summary_settings,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ContextSummarySettingsScreen(onBackPressed = onGoBack)
        }
    }

    data class ContextSummarySettingsAnchored(
            val initialSection: Int = 0,
    ) :
            Screen(
                navItem = NavItem.Settings,
                titleRes = R.string.screen_title_context_summary_settings,
                participatesInCrossfadeTransition = false,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ContextSummarySettingsScreen(
                onBackPressed = onGoBack,
                initialSection = initialSection,
            )
        }
    }

    data class ToolPkgComposeDsl(
        val containerPackageName: String,
        val uiModuleId: String,
        val title: String,
        val routeArgs: Map<String, Any?> = emptyMap(),
        override val keepAlive: Boolean = false
    ) : Screen() {
        override fun stableScreenKey(): String? =
            "toolpkg_keepalive:$containerPackageName:$uiModuleId"

        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ToolPkgComposeDslToolScreen(
                navController = navController,
                routeInstanceId = "screen:$containerPackageName:$uiModuleId",
                containerPackageName = containerPackageName,
                uiModuleId = uiModuleId,
                fallbackTitle = title,
                routeArgs = routeArgs
            )
        }

        @Composable
        override fun getTitle(): String = title
    }

    data class ToolPkgPluginConfig(
        val containerPackageName: String,
        val uiModuleId: String,
        val title: String,
        val routeArgs: Map<String, Any?> = emptyMap(),
        override val keepAlive: Boolean = false
    ) : Screen(navItem = NavItem.Packages) {
        override fun stableScreenKey(): String? =
            "toolpkg_keepalive:$containerPackageName:$uiModuleId"

        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ToolPkgComposeDslToolScreen(
                navController = navController,
                routeInstanceId = "legacy:$containerPackageName:$uiModuleId",
                containerPackageName = containerPackageName,
                uiModuleId = uiModuleId,
                fallbackTitle = title,
                routeArgs = routeArgs
            )
        }

        @Composable
        override fun getTitle(): String = title
    }

    // Toolbox secondary screens

    data object FileManager :
            Screen(
                navItem = NavItem.Toolbox,
                titleRes = R.string.screen_title_file_manager,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            val openFileManager = com.kiyori.app.ai.components.LocalKiyoriOpenFileManager.current
            if (openFileManager != null) {
                androidx.compose.runtime.LaunchedEffect(Unit) { onGoBack(); openFileManager() }
            } else {
                FileManagerToolScreen(navController = navController, onOpenSettings = { navigateTo(Settings) }, onOpenAiDialogue = { navigateTo(AiChat) })
            }
        }
    }

    data object Terminal :
            Screen(navItem = NavItem.Toolbox, titleRes = R.string.screen_title_terminal) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            TerminalToolScreen(navController = navController)
        }
    }

    data object TerminalSetup :
            Screen(navItem = NavItem.Toolbox, titleRes = R.string.screen_title_terminal) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            TerminalToolScreen(navController = navController, forceShowSetup = true)
        }
    }

    data class EnvironmentSetup(val category: String = "", val components: String = "") :
            Screen(navItem = NavItem.Toolbox, titleRes = R.string.screen_title_terminal) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            val ids = components.split(',').filter { it.matches(Regex("[a-z0-9-]{1,64}")) }.toSet()
            TerminalToolScreen(navController = navController, forceShowSetup = true,
                request = com.ai.assistance.operit.terminal.ui.EnvironmentRequest(category, ids, category == "office" || ids.any { it.startsWith("office-") }))
        }
    }

    data object TerminalAutoConfig :
            Screen(navItem = NavItem.Toolbox, titleRes = R.string.screen_title_terminal_auto_config) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            TerminalToolScreen(navController = navController, forceShowSetup = true)
        }
    }

    data object AppPermissions :
            Screen(navItem = NavItem.Toolbox, titleRes = R.string.screen_title_app_permissions) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            AppPermissionsToolScreen(navController = navController)
        }
    }

    data object UIDebugger :
            Screen(navItem = NavItem.Toolbox, titleRes = R.string.screen_title_ui_debugger) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            UIDebuggerToolScreen(navController = navController)
        }
    }

    data object ShellExecutor :
            Screen(navItem = NavItem.Toolbox, titleRes = R.string.screen_title_shell_executor) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ShellExecutorToolScreen(navController = navController)
        }
    }

    data object Logcat :
            Screen(navItem = NavItem.Toolbox, titleRes = R.string.screen_title_logcat) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            LogcatToolScreen(navController = navController)
        }
    }

    data object NetworkProxy : Screen(
        navItem = NavItem.Toolbox,
        titleRes = R.string.kiyori_network_proxy_title,
        usesEmbeddedSettingsTopBar = true,
    ) {
        @Composable
        override fun Content(
            navController: NavController,
            navigateTo: ScreenNavigationHandler,
            onGoBack: () -> Unit,
            hasBackgroundImage: Boolean,
            onLoading: (Boolean) -> Unit,
            onError: (String) -> Unit,
            onGestureConsumed: (Boolean) -> Unit,
        ) {
            com.kiyori.app.ai.shell.KiyoriNetworkProxySettingsPage(onBack = onGoBack)
        }
    }

    data object RuntimePerformance : Screen(navItem = NavItem.Toolbox, titleRes = R.string.runtime_performance_title) {
        @Composable
        override fun Content(
            navController: NavController,
            navigateTo: ScreenNavigationHandler,
            onGoBack: () -> Unit,
            hasBackgroundImage: Boolean,
            onLoading: (Boolean) -> Unit,
            onError: (String) -> Unit,
            onGestureConsumed: (Boolean) -> Unit,
        ) {
            com.kiyori.integration.performance.PerformanceMonitorRoute(onGoBack)
        }
    }

    data object SqlViewer :
            Screen(navItem = NavItem.Toolbox, titleRes = R.string.screen_title_sql_viewer) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            SqlViewerToolScreen(navController = navController)
        }
    }

    data object Anime : Screen(navItem = NavItem.Toolbox, titleRes = R.string.anime_title, usesEmbeddedSettingsTopBar = true) {
        @Composable
        override fun Content(
            navController: NavController, navigateTo: ScreenNavigationHandler, onGoBack: () -> Unit,
            hasBackgroundImage: Boolean, onLoading: (Boolean) -> Unit, onError: (String) -> Unit,
            onGestureConsumed: (Boolean) -> Unit,
        ) {
            com.kiyori.integration.ai.AnimeFeatureScreen(onBack = onGoBack,onOpenAiDialogue = { navigateTo(AiChat) })
        }
    }

    data object BilibiliBangumi : Screen(navItem = NavItem.Toolbox, titleRes = R.string.bilibili_bangumi_title, usesEmbeddedSettingsTopBar = true) {
        @Composable
        override fun Content(
            navController: NavController, navigateTo: ScreenNavigationHandler, onGoBack: () -> Unit,
            hasBackgroundImage: Boolean, onLoading: (Boolean) -> Unit, onError: (String) -> Unit,
            onGestureConsumed: (Boolean) -> Unit,
        ) {
            com.kiyori.integration.ai.BiliFeatureScreen(onBack = onGoBack,
                initialTab = com.kiyori.feature.bilibili.BiliTab.BANGUMI)
        }
    }

    data object BilibiliLibrary : Screen(navItem = NavItem.Toolbox, titleRes = R.string.bilibili_library_title, usesEmbeddedSettingsTopBar = true) {
        @Composable
        override fun Content(
            navController: NavController, navigateTo: ScreenNavigationHandler, onGoBack: () -> Unit,
            hasBackgroundImage: Boolean, onLoading: (Boolean) -> Unit, onError: (String) -> Unit,
            onGestureConsumed: (Boolean) -> Unit,
        ) {
            com.kiyori.integration.ai.BiliFeatureScreen(onBack = onGoBack,
                initialTab = com.kiyori.feature.bilibili.BiliTab.MINE)
        }
    }

    data object Bilibili : Screen(navItem = NavItem.Toolbox, titleRes = R.string.bilibili_title, usesEmbeddedSettingsTopBar = true) {
        @Composable
        override fun Content(
            navController: NavController, navigateTo: ScreenNavigationHandler, onGoBack: () -> Unit,
            hasBackgroundImage: Boolean, onLoading: (Boolean) -> Unit, onError: (String) -> Unit,
            onGestureConsumed: (Boolean) -> Unit,
        ) {
            com.kiyori.integration.ai.BiliFeatureScreen(onBack = onGoBack)
        }
    }

    // FFmpeg Toolbox / Media Studio screen
    data object FFmpegToolbox :
            Screen(
                navItem = NavItem.Toolbox,
                titleRes = R.string.screen_title_ffmpeg_toolbox,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            FFmpegToolboxScreen(navController = navController, onBack = onGoBack)
        }
    }

    // Question Bank screen (题库)
    data object QuestionBank :
            Screen(
                navItem = NavItem.Toolbox,
                titleRes = R.string.screen_title_question_bank,
                usesEmbeddedSettingsTopBar = true,
            ) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            QuestionBankScreen(
                onBack = onGoBack,
                hasBackgroundImage = hasBackgroundImage,
                onNavigateToSettings = { navigateTo(Settings) },
                onNavigateToUserPreferences = { navigateTo(UserPreferencesSettings) },
                onNavigateToModelConfig = { navigateTo(ModelConfig) },
                onNavigateToModelPrompts = { navigateTo(ModelPromptsSettings) },
                onNavigateToPackageManager = { navigateTo(Packages) },
                onLoading = onLoading,
                onError = onError,
                onGestureConsumed = onGestureConsumed,
            )
        }
    }

    // 流式Markdown演示屏幕
    data object MarkdownDemo :
            Screen(navItem = NavItem.Toolbox, titleRes = R.string.screen_title_markdown_demo) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            StreamMarkdownDemoScreen(onBackClick = onGoBack)
        }
    }

    // 工具测试屏幕
    data object ToolTester :
            Screen(navItem = NavItem.Toolbox, titleRes = R.string.screen_title_tool_tester) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            ToolTesterScreen(navController = navController)
        }
    }

    // 在MarkdownDemo对象后添加TextToSpeech对象
    data object TextToSpeech :
            Screen(navItem = NavItem.Toolbox, titleRes = R.string.screen_title_text_to_speech,
                usesEmbeddedSettingsTopBar = true, participatesInCrossfadeTransition = false) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            TextToSpeechToolScreen(onSettings = { navigateTo(TextToSpeechSettings) }, onBack = onGoBack)
        }
    }

    // Tools screens
    data object SpeechToText :
            Screen(navItem = NavItem.Toolbox, titleRes = R.string.screen_title_speech_to_text,
                usesEmbeddedSettingsTopBar = true, participatesInCrossfadeTransition = false) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            SpeechToTextToolScreen(onSettings = { navigateTo(SpeechToTextSettings) }, onBack = onGoBack)
        }
    }

    data object DefaultAssistantGuide :
            Screen(navItem = NavItem.Toolbox, titleRes = R.string.screen_title_default_assistant_guide) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            DefaultAssistantGuideToolScreen(navController = navController)
        }
    }


    data object ProcessLimitRemover : Screen(navItem = NavItem.Toolbox, titleRes = R.string.tool_process_limit_remover) {
        @Composable
        override fun Content(
            navController: NavController,
            navigateTo: ScreenNavigationHandler,
            onGoBack: () -> Unit,
            hasBackgroundImage: Boolean,
            onLoading: (Boolean) -> Unit,
            onError: (String) -> Unit,
            onGestureConsumed: (Boolean) -> Unit
        ) {
            ProcessLimitRemoverToolScreen(navController = navController)
        }
    }

    data object HtmlPackager : Screen(navItem = NavItem.Toolbox, titleRes = R.string.screen_title_html_packager) {
        @Composable
        override fun Content(
                navController: NavController,
                navigateTo: ScreenNavigationHandler,
                onGoBack: () -> Unit,
                hasBackgroundImage: Boolean,
                onLoading: (Boolean) -> Unit,
                onError: (String) -> Unit,
                onGestureConsumed: (Boolean) -> Unit
        ) {
            com.kiyori.integration.webtoapp.WebToAppRoute(onBack = onGoBack)
        }
    }

    // 获取屏幕标题
    @Composable
    open fun getTitle(): String {
        if (navItem == NavItem.Toolbox) {
            val context = androidx.compose.ui.platform.LocalContext.current
            val configuration = androidx.compose.ui.platform.LocalConfiguration.current
            val toolboxTitle = androidx.compose.runtime.remember(this, context, configuration) {
                com.kiyori.integration.ai.navigation.resolveToolboxTitle(
                    ScreenRouteRegistry.toolboxEntries(context),
                    ScreenRouteRegistry.routeIdOf(this),
                )
            }
            if (toolboxTitle != null) return toolboxTitle
        }
        return titleRes?.let { stringResource(it) } ?: ""
    }
}
