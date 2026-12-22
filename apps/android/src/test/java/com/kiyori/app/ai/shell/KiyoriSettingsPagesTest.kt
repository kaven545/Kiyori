package com.kiyori.app.ai.shell

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.FileManagerSettings
import com.kiyori.app.ai.navigation.RouteEntrySource
import com.kiyori.app.ai.screens.Screen
import com.kiyori.app.ai.screens.ScreenRouteRegistry
import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsHomeIconPalette
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.browser.WebSessionBrowserMenuTone
import com.kiyori.integration.ai.navigation.AppRouteCatalog
import com.kiyori.integration.ai.onboarding.KIYORI_PERMISSION_SETTINGS_PAGE_TITLE
import com.kiyori.platform.network.KiyoriProxySubscription
import com.kiyori.platform.network.KiyoriSubscriptionSourceType
import com.kiyori.platform.network.MihomoConfigSanitizer
import com.kiyori.platform.network.MihomoProxyGroupSummary
import com.kiyori.platform.network.MihomoRuntimeGroupState
import com.kiyori.platform.network.MihomoSubscriptionSummary
import com.kiyori.runtime.browser.browser.BrowserAdBlockState
import com.kiyori.runtime.browser.browser.BrowserDownloadEngine
import com.kiyori.runtime.browser.browser.BrowserDownloadNetworkPolicy
import com.kiyori.runtime.browser.browser.BrowserDownloadSettings
import com.kiyori.runtime.browser.browser.BrowserHomeMode
import com.kiyori.runtime.browser.browser.FRESH_INSTALL_BROWSER_SETTINGS
import com.kiyori.runtime.browser.browser.WebSessionBrowserSettings
import com.kiyori.runtime.browser.browser.formatAutomaticFloatingMinimumDuration
import com.kiyori.runtime.browser.browser.formatWebTextZoomPercent
import com.kiyori.runtime.browser.browser.isSupportedBrowserHomeUrl
import com.kiyori.runtime.browser.browser.parseAutomaticFloatingDurationSeconds
import com.kiyori.runtime.browser.userscript.ui.WebSessionUserscriptUiState
import com.kiyori.ui.components.settings.KIYORI_SETTINGS_WORKSPACE_COLLAPSE_DISTANCE_DP
import com.kiyori.ui.components.settings.KIYORI_SETTINGS_WORKSPACE_HORIZONTAL_PADDING_DP
import com.kiyori.ui.components.settings.KIYORI_SETTINGS_WORKSPACE_TOP_BAR_HEIGHT_DP
import com.kiyori.ui.components.settings.KIYORI_SETTINGS_WORKSPACE_VERTICAL_PADDING_DP
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsHeader
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.ui.components.settings.calculateKiyoriSettingsHeaderCollapseProgress
import com.kiyori.ui.components.settings.calculateKiyoriSettingsHeaderFrame
import com.kiyori.ui.components.settings.calculateKiyoriSettingsHeaderTitleEndPadding
import com.kiyori.ui.components.settings.calculateKiyoriSettingsWorkspaceHeaderOffset
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriSettingsPagesTest {
    @Test
    fun `current proxy route resolves nested group selection to the terminal node`() {
        val autoGroup =
            MihomoProxyGroupSummary(
                name = "自动选择",
                type = "url-test",
                options = listOf("东京-01", "新加坡-01"),
                manuallySelectable = false,
            )
        val subscription =
            KiyoriProxySubscription(
                id = "subscription",
                displayName = "测试订阅",
                sourceType = KiyoriSubscriptionSourceType.LOCAL_FILE,
                sourceLabel = "测试 YAML",
                sanitizedYaml = "proxies: []",
                createdAtEpochMillis = 1L,
                updatedAtEpochMillis = 1L,
                summary =
                    MihomoSubscriptionSummary(
                        groups = listOf(autoGroup),
                        rootCandidates = listOf("自动选择"),
                    ),
                selectedGroupItems =
                    mapOf(
                        MihomoConfigSanitizer.ROUTE_GROUP_NAME to "自动选择",
                        "自动选择" to "东京-01",
                    ),
            )

        val selection =
            resolveActiveProxySelection(
                subscription = subscription,
                runtimeGroups =
                    listOf(
                        MihomoRuntimeGroupState(
                            name = MihomoConfigSanitizer.ROUTE_GROUP_NAME,
                            type = "select",
                            currentItem = "自动选择",
                            allItems = listOf("自动选择"),
                        ),
                        MihomoRuntimeGroupState(
                            name = "自动选择",
                            type = "url-test",
                            currentItem = "东京-01",
                            allItems = listOf("东京-01", "新加坡-01"),
                        ),
                    ),
            )

        assertEquals(listOf("默认代理", "自动选择", "东京-01"), selection.chain)
        assertEquals("自动选择", selection.finalGroupName)
        assertEquals("东京-01", selection.selectedItemName)
    }

    @Test
    fun `shared settings header follows the reference start middle and pinned frames`() {
        assertEquals("网页浏览器", KIYORI_BROWSER_SETTINGS_PAGE_TITLE)
        assertEquals("文件下载器", KIYORI_DOWNLOAD_SETTINGS_PAGE_TITLE)
        assertEquals("视频播放器", KIYORI_PLAYER_SETTINGS_PAGE_TITLE)
        assertEquals("广告拦截器", KIYORI_AD_BLOCK_SETTINGS_PAGE_TITLE)
        assertEquals("更多功能", KIYORI_MORE_FEATURES_SETTINGS_PAGE_TITLE)
        assertEquals("权限管理", KIYORI_PERMISSION_SETTINGS_PAGE_TITLE)
        assertEquals(156, KIYORI_SETTINGS_THEME_MENU_WIDTH_DP)
        assertEquals(
            0f,
            calculateKiyoriSettingsHeaderCollapseProgress(0, 0, 72f),
            0.0001f,
        )
        assertEquals(
            0.5f,
            calculateKiyoriSettingsHeaderCollapseProgress(0, 36, 72f),
            0.0001f,
        )
        assertEquals(
            1f,
            calculateKiyoriSettingsHeaderCollapseProgress(1, 0, 72f),
            0.0001f,
        )

        val expanded = calculateKiyoriSettingsHeaderFrame(0f)
        assertEquals(128f, expanded.contentHeightDp, 0.0001f)
        assertEquals(32f, expanded.titleStartDp, 0.0001f)
        assertEquals(60f, expanded.titleTopDp, 0.0001f)
        assertEquals(26f, expanded.titleFontSizeSp, 0.0001f)

        val middle = calculateKiyoriSettingsHeaderFrame(0.5f)
        assertEquals(96f, middle.contentHeightDp, 0.0001f)
        assertEquals(43f, middle.titleStartDp, 0.0001f)
        assertEquals(40f, middle.titleTopDp, 0.0001f)
        assertEquals(23f, middle.titleFontSizeSp, 0.0001f)

        val pinned = calculateKiyoriSettingsHeaderFrame(1f)
        assertEquals(64f, pinned.contentHeightDp, 0.0001f)
        assertEquals(54f, pinned.titleStartDp, 0.0001f)
        assertEquals(20f, pinned.titleTopDp, 0.0001f)
        assertEquals(20f, pinned.titleFontSizeSp, 0.0001f)
        assertEquals(16.dp, calculateKiyoriSettingsHeaderTitleEndPadding(null))
        assertEquals(64.dp, calculateKiyoriSettingsHeaderTitleEndPadding(48.dp))
        assertEquals(112.dp, calculateKiyoriSettingsHeaderTitleEndPadding(96.dp))
        assertEquals(10, KIYORI_SETTINGS_ROW_VERTICAL_PADDING_DP)
        assertEquals(26, KIYORI_SETTINGS_SELECTION_CORNER_RADIUS_DP)
        assertEquals(48, KIYORI_SETTINGS_SELECTION_OPTION_MIN_HEIGHT_DP)
        assertEquals(10, KIYORI_SETTINGS_SELECTION_OPTION_VERTICAL_PADDING_DP)
        assertEquals(21, KIYORI_SETTINGS_SELECTION_CHECK_ICON_SIZE_DP)
        assertEquals(12, KIYORI_SETTINGS_SELECTION_CANCEL_VERTICAL_PADDING_DP)
        assertEquals(RoundedCornerShape(12.dp), KiyoriUiShapes.field)
        assertEquals(18, KIYORI_SETTINGS_FIELD_HORIZONTAL_PADDING_DP)
        assertEquals(56, KIYORI_SETTINGS_WORKSPACE_TOP_BAR_HEIGHT_DP)
        assertEquals(16, KIYORI_SETTINGS_WORKSPACE_HORIZONTAL_PADDING_DP)
        assertEquals(12, KIYORI_SETTINGS_WORKSPACE_VERTICAL_PADDING_DP)
    }

    @Test
    fun `workspace header consumes upward scroll and only expands from unconsumed downward scroll`() {
        assertEquals(
            36f,
            calculateKiyoriSettingsWorkspaceHeaderOffset(0f, -36f, 72f),
            0.0001f,
        )
        assertEquals(
            72f,
            calculateKiyoriSettingsWorkspaceHeaderOffset(36f, -60f, 72f),
            0.0001f,
        )
        assertEquals(
            52f,
            calculateKiyoriSettingsWorkspaceHeaderOffset(72f, 20f, 72f),
            0.0001f,
        )
        assertEquals(
            0f,
            calculateKiyoriSettingsWorkspaceHeaderOffset(0f, 20f, 72f),
            0.0001f,
        )
        assertEquals(72, KIYORI_SETTINGS_WORKSPACE_COLLAPSE_DISTANCE_DP)

        val workspaceSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/ui/components/settings/KiyoriSettingsWorkspacePage.kt",
            ).readText()
        assertTrue(workspaceSource.contains("nestedScroll(nestedScrollConnection)"))
        assertTrue(workspaceSource.contains("override fun onPostScroll("))
        assertTrue(workspaceSource.contains("KiyoriCollapsingSettingsHeader("))
        assertEquals(2, workspaceSource.split("source != NestedScrollSource.UserInput").size - 1)
        assertFalse(workspaceSource.contains("contentWindowInsets = WindowInsets.safeDrawing"))
        listOf("ModelConfigScreen.kt", "FunctionalConfigScreen.kt").forEach { fileName ->
            assertTrue(
                repositoryFile(
                    "apps/android/src/main/java/com/kiyori/feature/settings/screens/" +
                        fileName,
                ).readText().contains("KiyoriSettingsWorkspacePage("),
            )
        }
    }

    @Test
    fun `all settings root and capability pages use the shared collapsing title host`() {
        listOf(
            "KiyoriSettingsHomePage.kt",
            "KiyoriApplicationSettingsPages.kt",
            "KiyoriMoreFeaturesSettingsPage.kt",
            "KiyoriBrowserSettingsPage.kt",
            "KiyoriDownloadSettingsPage.kt",
            "KiyoriPlayerSettingsPage.kt",
            "KiyoriAdBlockSettingsPage.kt",
            "KiyoriNetworkProxySettingsPage.kt",
            "KiyoriBrowserPasswordManagerPage.kt",
            "KiyoriBrowserTextSizePage.kt",
        ).forEach { fileName ->
            val source =
                repositoryFile(
                    "apps/android/src/main/java/com/kiyori/app/ai/shell/" +
                        fileName,
                ).readText()
            assertTrue(
                "$fileName must use the shared collapsing title host",
                source.contains("KiyoriCollapsingSettingsPage("),
            )
        }
        val settingsHomeSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriSettingsHomePage.kt",
            ).readText()
        assertTrue(settingsHomeSource.contains("collapseOnScroll = false"))
        val permissionSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/integration/ai/onboarding/KiyoriPermissionsSettingsPage.kt",
            ).readText()
        assertTrue(permissionSource.contains("KiyoriCollapsingSettingsPage("))
    }

    @Test
    fun `settings home keeps four three-item groups and exposes real settings actions`() {
        assertEquals(
            listOf(3, 3, 3, 3),
            kiyoriSettingsHomeGroups.map { group -> group.size },
        )
        assertEquals(
            listOf(
                "我的账号",
                "AI 助手",
                "工具箱",
                "网页浏览器",
                "文件下载器",
                "文件管理器",
                "视频播放器",
                "音乐播放器",
                "广告拦截器",
                "界面定制",
                "数据备份",
                "更多功能",
            ),
            kiyoriSettingsHomeGroups.flatten().map(KiyoriSettingsHomeEntry::title),
        )
        assertEquals(
            listOf("我的账号"),
            kiyoriSettingsHomeGroups
                .flatten()
                .filter { entry ->
                    entry.action == KiyoriSettingsHomeAction.OPEN_ACCOUNT_CONNECTIONS
                }
                .map(KiyoriSettingsHomeEntry::title),
        )
        assertEquals(
            listOf("AI 助手"),
            kiyoriSettingsHomeGroups
                .flatten()
                .filter { entry ->
                    entry.action == KiyoriSettingsHomeAction.OPEN_AI_ASSISTANT
                }
                .map(KiyoriSettingsHomeEntry::title),
        )
        assertEquals(
            listOf("工具箱"),
            kiyoriSettingsHomeGroups
                .flatten()
                .filter { entry -> entry.action == KiyoriSettingsHomeAction.OPEN_MINI_APP_SETTINGS }
                .map(KiyoriSettingsHomeEntry::title),
        )
        assertEquals(
            listOf("网页浏览器"),
            kiyoriSettingsHomeGroups
                .flatten()
                .filter { entry ->
                    entry.action == KiyoriSettingsHomeAction.OPEN_BROWSER_SETTINGS
                }
                .map(KiyoriSettingsHomeEntry::title),
        )
        assertEquals(
            listOf("文件下载器"),
            kiyoriSettingsHomeGroups
                .flatten()
                .filter { entry ->
                    entry.action == KiyoriSettingsHomeAction.OPEN_DOWNLOAD_SETTINGS
                }
                .map(KiyoriSettingsHomeEntry::title),
        )
        assertEquals(
            listOf("文件管理器"),
            kiyoriSettingsHomeGroups
                .flatten()
                .filter { entry ->
                    entry.title == "文件管理器" &&
                        entry.action == KiyoriSettingsHomeAction.OPEN_FILE_MANAGER_SETTINGS
                }
                .map(KiyoriSettingsHomeEntry::title),
        )
        val settingsHomeSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriSettingsHomePage.kt",
            ).readText()
        assertTrue(settingsHomeSource.contains("OPEN_FILE_MANAGER_SETTINGS -> onOpenFileManagerSettings()"))
        assertFalse(settingsHomeSource.contains("onOpenFileManager()"))
        assertEquals(
            listOf("视频播放器"),
            kiyoriSettingsHomeGroups
                .flatten()
                .filter { entry ->
                    entry.action == KiyoriSettingsHomeAction.OPEN_PLAYER_SETTINGS
                }
                .map(KiyoriSettingsHomeEntry::title),
        )
        assertTrue(
            kiyoriSettingsHomeGroups
                .flatten()
                .none { entry ->
                    entry.title in setOf("语音服务", "文档工作台", "日志记录器", "开发手册")
                },
        )
        assertEquals(
            listOf("界面定制"),
            kiyoriSettingsHomeGroups
                .flatten()
                .filter { entry ->
                    entry.action == KiyoriSettingsHomeAction.OPEN_APPEARANCE_SETTINGS
                }
                .map(KiyoriSettingsHomeEntry::title),
        )
        assertEquals(
            listOf("数据备份"),
            kiyoriSettingsHomeGroups
                .flatten()
                .filter { entry ->
                    entry.action == KiyoriSettingsHomeAction.OPEN_DATA_SETTINGS
                }
                .map(KiyoriSettingsHomeEntry::title),
        )
        assertEquals(
            listOf("更多功能"),
            kiyoriSettingsHomeGroups
                .flatten()
                .filter { entry ->
                    entry.action == KiyoriSettingsHomeAction.OPEN_MORE_FEATURES
                }
                .map(KiyoriSettingsHomeEntry::title),
        )
    }

    @Test
    fun `settings density and child-page presentation follow the compact visual contract`() {
        val settingsHomeSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriSettingsHomePage.kt",
            ).readText()
        assertEquals(54, KIYORI_SETTINGS_HOME_ROW_HEIGHT_DP)
        assertTrue(settingsHomeSource.contains(".heightIn(min = KIYORI_SETTINGS_HOME_ROW_HEIGHT_DP.dp)"))
        assertTrue(settingsHomeSource.contains("top = 10.dp, bottom = 10.dp"))
        assertTrue(settingsHomeSource.contains("KiyoriSettingsIconBadge(entry.icon)"))
        val settingsBadgeSource = repositoryFile(
            "apps/android/src/main/java/com/kiyori/ui/components/KiyoriSettingsIconBadge.kt",
        ).readText()
        // 外框和内部图标由共享徽标持有；主页只负责调用，两个尺寸断言都应跟随实际 owner。
        assertTrue(settingsBadgeSource.contains(".size(34.dp)"))
        assertTrue(settingsBadgeSource.contains("modifier = Modifier.size(17.dp)"))

        val chatHeaderSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/feature/chat/components/ChatScreenHeader.kt",
            ).readText()
        assertTrue(chatHeaderSource.contains("padding(horizontal = 16.dp, vertical = KIYORI_SECONDARY_BAR_VERTICAL_PADDING_DP.dp)"))
        assertEquals(2, com.kiyori.design.theme.KIYORI_SECONDARY_BAR_VERTICAL_PADDING_DP)

        val settingsUiSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriSettingsUi.kt",
            ).readText()
        // 参考图分组行仅在调用者提供图标时显示语义徽标，不能再忽略已有参数。
        assertTrue(settingsUiSource.contains("icon?.let"))
        assertTrue(settingsUiSource.contains("KiyoriSemanticIconBadge(it, iconTone"))
        assertTrue(settingsUiSource.contains("containerSize = 32.dp, iconSize = 20.dp"))

        val userPreferencesSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/feature/settings/screens/UserPreferencesSettingsScreen.kt",
            ).readText()
        val artifactStorageSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/feature/settings/screens/ArtifactStorageSettingsScreen.kt",
            ).readText()
        // 嵌入了设置顶栏的页面由 AppContent 统一持有 IME/导航栏 inset，子页不得重复发布或叠加 padding。
        listOf(userPreferencesSource, artifactStorageSource).forEach { source ->
            assertFalse(source.contains("setUseScreenImePadding"))
            assertFalse(source.contains("setScreenSoftInputMode"))
            assertFalse(source.contains(".imePadding()"))
            assertFalse(source.contains(".navigationBarsPadding()"))
        }
        val appContentSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/app/ai/components/AppContent.kt",
            ).readText()
        assertTrue(appContentSource.contains("val settingsOwnsIme = currentScreen.usesEmbeddedSettingsTopBar"))
        assertTrue(appContentSource.contains("Modifier.imePadding()"))

        val modelPromptsSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/feature/settings/screens/ModelPromptsSettingsScreen.kt",
            ).readText()
        listOf(
            "toolbarBackButtonColor = cropOnToolbarColor",
            "toolbarTintColor = cropOnToolbarColor",
            "activityMenuIconColor = cropOnToolbarColor",
            "activityMenuTextColor = cropOnToolbarColor",
            "activityBackgroundColor = cropSurfaceColor",
            "backgroundColor = cropOverlayColor",
        ).forEach { contract ->
            assertEquals(2, modelPromptsSource.split(contract).size - 1)
        }
        assertTrue(modelPromptsSource.contains("Surface(") && modelPromptsSource.contains("primaryContainer"))
        assertFalse(modelPromptsSource.contains("PrimaryTabRow"))

        val appManifestSource = repositoryFile("apps/android/src/main/AndroidManifest.xml").readText()
        assertTrue(appManifestSource.contains("com.canhub.cropper.CropImageActivity"))
        assertTrue(appManifestSource.contains("@style/Theme.Kiyori.Cropper"))

        val cropperThemeSource = repositoryFile("apps/android/src/main/res/values/themes.xml").readText()
        val cropperNightThemeSource = repositoryFile("apps/android/src/main/res/values-night/themes.xml").readText()
        listOf(cropperThemeSource, cropperNightThemeSource).forEach { themeSource ->
            assertTrue(themeSource.contains("name=\"Theme.Kiyori.Cropper\" parent=\"Theme.MaterialComponents.DayNight.DarkActionBar\""))
        }

        val chineseStringsSource = repositoryFile("apps/android/src/main/res/values/strings.xml").readText()
        assertTrue(
            chineseStringsSource.contains(
                "<string name=\"kiyori_ai_settings_prompts_roles\">角色卡和提示词</string>",
            ),
        )
        assertTrue(
            chineseStringsSource.contains(
                "<string name=\"screen_title_model_prompts_settings\">@string/kiyori_ai_settings_prompts_roles</string>",
            ),
        )
    }

    @Test
    fun `more features exposes legal documents and the native permission center`() {
        assertEquals(
            listOf("系统与网络", "开源与法律", "使用引导"),
            kiyoriMoreFeaturesSettingsGroups.map(KiyoriMoreFeaturesSettingsGroupSpec::title),
        )
        assertEquals(
            listOf(KiyoriMoreFeaturesSettingsAction.OPEN_ONBOARDING_REVIEW),
            kiyoriMoreFeaturesSettingsGroups.last().entries.map { it.action },
        )
        assertFalse(kiyoriMoreFeaturesSettingsGroups.single { it.title == "开源与法律" }
            .entries.any { it.action == KiyoriMoreFeaturesSettingsAction.OPEN_ONBOARDING_REVIEW })
        val entries =
            kiyoriMoreFeaturesSettingsGroups
                .flatMap(KiyoriMoreFeaturesSettingsGroupSpec::entries)
        assertEquals(
            listOf("权限管理", "存储与路径", "网络代理", "日志控制台", "开源协议", "用户协议", "隐私政策", "重新查看首次引导"),
            entries.map(KiyoriMoreFeaturesSettingsEntrySpec::title),
        )
        assertEquals(
            listOf(
                KiyoriSemanticTone.GREEN,
                KiyoriSemanticTone.PURPLE,
                KiyoriSemanticTone.CYAN,
                KiyoriSemanticTone.CYAN,
                KiyoriSemanticTone.ORANGE,
                KiyoriSemanticTone.BLUE,
                KiyoriSemanticTone.PURPLE,
                KiyoriSemanticTone.BLUE,
            ),
            entries.map(KiyoriMoreFeaturesSettingsEntrySpec::iconTone),
        )
        val agreementEntry =
            entries.single { entry ->
                entry.action == KiyoriMoreFeaturesSettingsAction.OPEN_USER_AGREEMENT
            }
        assertTrue(agreementEntry.description.contains("服务边界"))
        val privacyEntry =
            entries.single { entry ->
                entry.action == KiyoriMoreFeaturesSettingsAction.OPEN_PRIVACY_POLICY
            }
        assertTrue(privacyEntry.description.contains("数据"))
        val openSourceEntry =
            entries.single { entry ->
                entry.action == KiyoriMoreFeaturesSettingsAction.OPEN_OPEN_SOURCE
            }
        assertTrue(openSourceEntry.description.contains("许可证"))

        val permissionEntry =
            entries.single { entry ->
                entry.action == KiyoriMoreFeaturesSettingsAction.OPEN_PERMISSIONS
            }
        assertEquals("权限管理", permissionEntry.title)
        assertTrue(permissionEntry.description.contains("应用权限"))
        assertTrue(permissionEntry.description.contains("系统访问"))
        assertTrue(permissionEntry.description.contains("高级设备能力"))
        assertEquals(
            KiyoriMoreFeaturesSettingsAction.entries.toSet(),
            entries.map { entry -> entry.action }.toSet(),
        )
    }

    @Test
    fun `permission center stays independent from the legacy demo loading chain`() {
        val source =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/integration/ai/onboarding/KiyoriPermissionsSettingsPage.kt",
            ).readText()

        assertTrue(source.contains("readKiyoriPermissionSnapshot"))
        assertTrue(source.contains("kiyoriPermissionGroups"))
        assertTrue(source.contains("ActivityResultContracts.RequestMultiplePermissions"))
        assertFalse(source.contains("ShizukuDemoScreen"))
        assertFalse(source.contains("DemoStateManager"))
        assertFalse(source.contains("MCPSharedSession"))
        assertFalse(source.contains("refreshNodejsPythonEnvironment"))
        assertFalse(source.contains("正在加载应用状态"))
    }

    @Test
    fun `application settings roots keep AI application and data ownership separated`() {
        assertEquals(
            R.string.kiyori_account_settings_title,
            KIYORI_ACCOUNT_SETTINGS_PAGE_TITLE_RES,
        )
        assertEquals(
            R.string.kiyori_data_settings_title,
            KIYORI_DATA_SETTINGS_PAGE_TITLE_RES,
        )
        assertEquals(
            R.string.kiyori_avatar_settings_title,
            KIYORI_AVATAR_SETTINGS_PAGE_TITLE_RES,
        )
        assertEquals(
            R.string.kiyori_voice_wakeup_settings_title,
            KIYORI_VOICE_WAKEUP_SETTINGS_PAGE_TITLE_RES,
        )
        assertEquals(
            listOf(4, 4, 3, 2),
            kiyoriAiAssistantSettingsGroups.map { group -> group.entries.size },
        )
        assertEquals(
            listOf(
                R.string.kiyori_ai_settings_group_model_generation,
                R.string.kiyori_ai_settings_group_personalization,
                R.string.kiyori_ai_settings_group_context_tools,
                R.string.kiyori_ai_settings_group_service_usage,
            ),
            kiyoriAiAssistantSettingsGroups.map { group -> group.titleRes },
        )
        assertEquals(
            listOf(
                R.string.kiyori_ai_settings_model_api,
                R.string.kiyori_ai_settings_engines,
                R.string.kiyori_ai_settings_function_models,
                R.string.kiyori_ai_settings_prompts_roles,
                R.string.kiyori_ai_settings_user_profile,
                R.string.kiyori_ai_settings_avatar,
                R.string.kiyori_ai_settings_reply_expression,
                R.string.kiyori_ai_settings_voice_wakeup,
                R.string.kiyori_ai_settings_context_summary,
                R.string.kiyori_ai_settings_tool_permissions,
                R.string.kiyori_ai_settings_artifact_storage,
                R.string.kiyori_ai_settings_usage_cost,
                R.string.kiyori_ai_settings_lan_automation,
            ),
            kiyoriAiAssistantSettingsGroups
                .flatMap { group -> group.entries }
                .map { entry -> entry.titleRes },
        )
        assertEquals(
            KiyoriAiAssistantSettingsAction.entries.toSet(),
            kiyoriAiAssistantSettingsGroups
                .flatMap { group -> group.entries }
                .map { entry -> entry.action }
                .toSet(),
        )
        assertEquals(
            listOf(
                R.string.kiyori_appearance_settings_language_title,
                R.string.kiyori_appearance_settings_theme_title,
                R.string.kiyori_appearance_settings_global_display_title,
                R.string.kiyori_appearance_settings_layout_title,
            ),
            kiyoriAppearanceSettingsGroups
                .flatMap { group -> group.entries }
                .map { entry -> entry.titleRes },
        )
        assertEquals(
            listOf(
                R.string.kiyori_appearance_settings_group_appearance_title,
                R.string.kiyori_appearance_settings_group_display_title,
            ),
            kiyoriAppearanceSettingsGroups.map { group -> group.titleRes },
        )
        assertEquals(
            KiyoriAppearanceSettingsAction.entries.toSet(),
            kiyoriAppearanceSettingsGroups
                .flatMap { group -> group.entries }
                .map { entry -> entry.action }
                .toSet(),
        )
        assertEquals(
            listOf(
                R.string.kiyori_data_settings_backup_title,
                R.string.kiyori_data_settings_chat_history_title,
            ),
            kiyoriDataSettingsGroups
                .flatMap { group -> group.entries }
                .map { entry -> entry.titleRes },
        )
        assertEquals(
            listOf(
                R.string.kiyori_data_settings_group_backup_title,
                R.string.kiyori_data_settings_chat_group_title,
            ),
            kiyoriDataSettingsGroups.map { group -> group.titleRes },
        )
        assertEquals(
            KiyoriDataSettingsAction.entries.toSet(),
            kiyoriDataSettingsGroups
                .flatMap { group -> group.entries }
                .map { entry -> entry.action }
                .toSet(),
        )
        assertTrue(
            kiyoriAiAssistantSettingsGroups.all { group ->
                group.titleRes != 0 &&
                    group.descriptionRes != 0 &&
                    group.entries.all { entry ->
                        entry.titleRes != 0 && entry.descriptionRes != 0
                    } &&
                    group.entries.map { entry -> entry.iconTone }.toSet().size ==
                    group.entries.size
            },
        )
        assertTrue(
            (kiyoriAppearanceSettingsGroups + kiyoriDataSettingsGroups).all { group ->
                group.titleRes != 0 &&
                    group.descriptionRes != 0 &&
                    group.entries.all { entry ->
                        entry.titleRes != 0 && entry.descriptionRes != 0
                    } &&
                    group.entries.map { entry -> entry.iconTone }.toSet().size ==
                    group.entries.size
            },
        )
        assertEquals(
            KiyoriSemanticTone.entries.toSet(),
            (
                kiyoriAiAssistantSettingsGroups
                    .flatMap { group -> group.entries }
                    .map { entry -> entry.iconTone } +
                    (kiyoriAppearanceSettingsGroups + kiyoriDataSettingsGroups)
                        .flatMap { group -> group.entries }
                        .map { entry -> entry.iconTone }
            ).toSet(),
        )
        assertEquals(
            R.string.kiyori_appearance_settings_theme_desc,
            kiyoriAppearanceSettingsGroups
                .flatMap { group -> group.entries }
                .single { entry -> entry.action == KiyoriAppearanceSettingsAction.OPEN_THEME }
                .descriptionRes,
        )
    }

    @Test
    fun `settings quick theme resolves selection and effective appearance from the sole owner`() {
        assertEquals(
            KiyoriSettingsQuickTheme.FOLLOW_SYSTEM,
            resolveKiyoriSettingsQuickTheme(
                useSystemTheme = true,
                themeMode = UserPreferencesManager.THEME_MODE_LIGHT,
            ),
        )
        assertEquals(
            KiyoriSettingsQuickTheme.LIGHT,
            resolveKiyoriSettingsQuickTheme(
                useSystemTheme = false,
                themeMode = UserPreferencesManager.THEME_MODE_LIGHT,
            ),
        )
        assertEquals(
            KiyoriSettingsQuickTheme.DARK,
            resolveKiyoriSettingsQuickTheme(
                useSystemTheme = false,
                themeMode = UserPreferencesManager.THEME_MODE_DARK,
            ),
        )
        assertTrue(
            resolveKiyoriSettingsEffectiveDarkTheme(
                useSystemTheme = true,
                themeMode = UserPreferencesManager.THEME_MODE_LIGHT,
                systemDarkTheme = true,
            ),
        )
        assertFalse(
            resolveKiyoriSettingsEffectiveDarkTheme(
                useSystemTheme = false,
                themeMode = UserPreferencesManager.THEME_MODE_LIGHT,
                systemDarkTheme = true,
            ),
        )
    }

    @Test
    fun `settings home uses twelve unique icons and semantic palettes`() {
        val entries = kiyoriSettingsHomeGroups.flatten()

        assertEquals(12, entries.size)
        assertEquals(12, entries.map { entry -> entry.icon.name }.toSet().size)
        assertEquals(
            KiyoriSettingsHomeIconPalette.entries.toList(),
            entries.map { entry -> entry.iconPalette },
        )
    }

    @Test
    fun `application settings roots round trip through the native route registry`() {
        listOf(
            Screen.AccountConnectionsSettings,
            Screen.Settings,
            Screen.AvatarSettings,
            Screen.VoiceWakeupSettings,
            Screen.TextToSpeechSettings,
            Screen.SpeechToTextSettings,
            Screen.AppearanceSettings,
            Screen.DataManagementSettings,
        ).forEach { screen ->
            val entry =
                AppRouteCatalog.toEntry(
                    screen = screen,
                    source = RouteEntrySource.KIYORI_SETTINGS,
                )

            assertEquals(RouteEntrySource.KIYORI_SETTINGS, entry.source)
            assertEquals(screen, ScreenRouteRegistry.screenFromEntry(entry))
            assertEquals(screen, ScreenRouteRegistry.buildScreen(entry.routeId, emptyMap()))
        }
    }

    @Test
    fun `every application settings child round trips through the Kiyori settings source`() {
        listOf(
            Screen.GitHubAccount,
            Screen.KiyoriAccountDetail,
            Screen.KiyoriAccountAccess,
            Screen.KiyoriAccountSecurity,
            Screen.GoogleAccount,
            Screen.ChatGptAccount,
            Screen.DeepSeekAccount,
            Screen.EngineManagement,
            Screen.BilibiliAccount,
            Screen.DoubaoAccount,
            Screen.BangumiAccount,
            Screen.UserPreferencesSettings,
            Screen.ModelConfig,
            Screen.MnnModelDownload,
            Screen.FunctionalConfig,
            Screen.ModelPromptsSettings,
            Screen.PersonaCardGeneration,
            Screen.WaifuModeSettings,
            Screen.CustomEmojiManagement,
            Screen.TagMarket,
            Screen.ArtifactStorageSettings,
            Screen.ContextSummarySettings,
            Screen.ToolPermission,
            Screen.TokenUsageStatistics,
            Screen.ExternalHttpChatSettings,
            Screen.ThemeSettings,
            Screen.GlobalDisplaySettings,
            Screen.LayoutAdjustmentSettings,
            Screen.ChatHistorySettings,
            Screen.ChatBackupSettings,
            Screen.LanguageSettings,
            Screen.TextToSpeechSettings,
            Screen.SpeechToTextSettings,
            Screen.TextToSpeech,
        ).forEach { screen ->
            val entry =
                AppRouteCatalog.toEntry(
                    screen = screen,
                    source = RouteEntrySource.KIYORI_SETTINGS,
                )

            assertEquals(RouteEntrySource.KIYORI_SETTINGS, entry.source)
            assertEquals(screen, ScreenRouteRegistry.screenFromEntry(entry))
            assertEquals(screen, ScreenRouteRegistry.buildScreen(entry.routeId, emptyMap()))
        }
    }

    @Test
    fun `all settings surfaces own their embedded settings top bar`() {
        listOf(
            Screen.Settings,
            Screen.AccountConnectionsSettings,
            Screen.AppearanceSettings,
            Screen.DataManagementSettings,
            Screen.GitHubAccount,
            Screen.KiyoriAccountDetail,
            Screen.KiyoriAccountAccess,
            Screen.KiyoriAccountSecurity,
            Screen.GoogleAccount,
            Screen.ChatGptAccount,
            Screen.DeepSeekAccount,
            Screen.EngineManagement,
            Screen.BilibiliAccount,
            Screen.DoubaoAccount,
            Screen.BangumiAccount,
            Screen.UserPreferencesSettings,
            Screen.ToolPermission,
            Screen.TokenUsageStatistics,
            Screen.ExternalHttpChatSettings,
            Screen.ModelConfig,
            Screen.FunctionalConfig,
            Screen.ContextSummarySettings,
            Screen.MnnModelDownload,
            Screen.ModelPromptsSettings,
            Screen.PersonaCardGeneration,
            Screen.WaifuModeSettings,
            Screen.CustomEmojiManagement,
            Screen.TagMarket,
            Screen.ArtifactStorageSettings,
            Screen.ThemeSettings,
            Screen.GlobalDisplaySettings,
            Screen.LayoutAdjustmentSettings,
            Screen.ChatHistorySettings,
            Screen.ChatBackupSettings,
            Screen.LanguageSettings,
        ).forEach { screen ->
            assertTrue(screen.usesEmbeddedSettingsTopBar)
        }
        listOf(
            "ModelConfigScreen.kt",
            "FunctionalConfigScreen.kt",
            "ContextSummarySettingsScreen.kt",
            "MnnModelDownloadScreen.kt",
            "ModelPromptsSettingsScreen.kt",
            "PersonaCardGenerationScreen.kt",
            "TagMarketScreen.kt",
            "TokenUsageStatisticsScreen.kt",
            "ToolPermissionSettingsScreen.kt",
            "UserPreferencesSettingsScreen.kt",
            "WaifuModeSettingsScreen.kt",
            "CustomEmojiManagementScreen.kt",
            "ArtifactStorageSettingsScreen.kt",
            "ExternalHttpChatSettingsScreen.kt",
            "GitHubAccountScreen.kt",
            "ThemeSettingsScreen.kt",
            "GlobalDisplaySettingsScreen.kt",
            "LayoutAdjustmentSettingsScreen.kt",
            "ChatHistorySettingsScreen.kt",
            "ChatBackupSettingsScreen.kt",
            "LanguageSettingsScreen.kt",
        ).forEach { fileName ->
            assertTrue(
                repositoryFile(
                    "apps/android/src/main/java/com/kiyori/feature/settings/screens/" +
                        fileName,
                ).readText().contains("KiyoriSettingsWorkspacePage("),
            )
        }
        val connected = repositoryFile(
            "apps/android/src/main/java/com/kiyori/app/ai/shell/ConnectedAccountScreens.kt",
        ).readText()
        assertTrue(connected.contains("KiyoriSettingsWorkspacePage("))
    }

    @Test
    fun `invalid persisted custom headers stay explicit and cannot be auto saved`() {
        val source =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/feature/settings/screens/ModelConfigScreen.kt",
            ).readText()
        val parser =
            source
                .substringAfter("private fun parseHeaderEntries(")
                .substringBefore("private fun serializeHeaderEntries(")
        val parseFailure =
            parser
                .substringAfter("catch (error: Exception) {")
                .substringBeforeLast("}")

        assertTrue(source.contains("HeaderEntriesState.InvalidPersistedJson"))
        assertTrue(source.contains("R.string.model_config_custom_headers_invalid"))
        assertTrue(parseFailure.contains("AppLogger.e("))
        assertTrue(parseFailure.contains("HeaderEntriesState.InvalidPersistedJson"))
        assertFalse(parseFailure.contains("emptyList()"))

        val customHeadersSection =
            source
                .substringAfter("private fun CustomHeadersSettingsSection(")
                .substringBefore("@Composable\nprivate fun ContextSummarySettingsSection(")
        val registeredSaveAction =
            customHeadersSection
                .substringAfter("RegisterModelConfigSaveAction(")
                .substringBefore("if (readyHeadersState != null) {")
        assertTrue(
            registeredSaveAction.contains(
                "if (current is HeaderEntriesState.Ready)",
            ),
        )
        assertTrue(
            registeredSaveAction.contains(
                "persistHeaders(serializeHeaderEntries(current.entries))",
            ),
        )

        val autoSaveBlock =
            customHeadersSection
                .substringAfter("if (readyHeadersState != null) {")
                .substringBefore("val configuredHeadersCount")
        assertTrue(autoSaveBlock.contains("DebouncedModelConfigAutoSaveEffect("))
        assertTrue(
            autoSaveBlock.contains(
                "check(current is HeaderEntriesState.Ready)",
            ),
        )
    }

    @Test
    fun `download settings use player style groups and expose every download consumer`() {
        assertEquals(
            listOf(5, 4, 2, 2, 1),
            kiyoriDownloadSettingsGroups.map { group -> group.entries.size },
        )
        assertEquals(
            listOf(
                "默认下载器",
                "默认保存位置",
                "并行下载任务",
                "普通文件线程数",
                "M3U8 线程数",
                "网络条件",
                "允许漫游下载",
                "完成与失败通知",
                "系统通知设置",
                "M3U8 离线包",
                "下载分块大小",
                "安装包自动清理",
                "跳过下载确认",
                "HTTP 协议",
            ),
            kiyoriDownloadSettingsGroups
                .flatMap(KiyoriDownloadSettingsGroupSpec::entries)
                .map(KiyoriDownloadSettingsEntrySpec::title),
        )
        assertEquals(
            mapOf(
                "默认下载器" to KiyoriDownloadSettingsAction.SELECT_DOWNLOAD_ENGINE,
                "默认保存位置" to KiyoriDownloadSettingsAction.SELECT_DOWNLOAD_DIRECTORY,
                "并行下载任务" to
                    KiyoriDownloadSettingsAction.SELECT_MAX_CONCURRENT_TASKS,
                "普通文件线程数" to
                    KiyoriDownloadSettingsAction.SELECT_NORMAL_THREAD_COUNT,
                "M3U8 线程数" to
                    KiyoriDownloadSettingsAction.SELECT_M3U8_THREAD_COUNT,
                "网络条件" to
                    KiyoriDownloadSettingsAction.SELECT_NETWORK_POLICY,
                "允许漫游下载" to
                    KiyoriDownloadSettingsAction.TOGGLE_ALLOW_ROAMING,
                "完成与失败通知" to
                    KiyoriDownloadSettingsAction.TOGGLE_RESULT_NOTIFICATIONS,
                "系统通知设置" to
                    KiyoriDownloadSettingsAction.OPEN_NOTIFICATION_SETTINGS,
                "M3U8 离线包" to
                    KiyoriDownloadSettingsAction.TOGGLE_M3U8_OFFLINE_PACKAGE,
                "下载分块大小" to
                    KiyoriDownloadSettingsAction.SELECT_CHUNK_SIZE,
                "安装包自动清理" to
                    KiyoriDownloadSettingsAction.TOGGLE_AUTO_CLEAN_APK,
                "跳过下载确认" to
                    KiyoriDownloadSettingsAction.TOGGLE_SKIP_CONFIRMATION,
                "HTTP 协议" to
                    KiyoriDownloadSettingsAction.SELECT_DOWNLOAD_PROTOCOL,
            ),
            kiyoriDownloadSettingsGroups
                .flatMap(KiyoriDownloadSettingsGroupSpec::entries)
                .associate { entry -> entry.title to entry.action },
        )
        assertEquals(
            listOf(
                "下载器与性能",
                "网络与后台",
                "M3U8 与存储",
                "安装与确认",
                "网络协议",
            ),
            kiyoriDownloadSettingsGroups.map(KiyoriDownloadSettingsGroupSpec::title),
        )
        assertTrue(
            kiyoriDownloadSettingsGroups.all { group ->
                group.description.isNotBlank() &&
                    group.entries.all { entry -> entry.description.isNotBlank() }
            },
        )
        assertEquals("12MB", formatBrowserDownloadChunkSize(12288))
        assertEquals("256KB", formatBrowserDownloadChunkSize(256))
        assertEquals(
            listOf(
                "默认下载器",
                "网络条件",
                "允许漫游下载",
                "系统通知设置",
                "跳过下载确认",
            ),
            kiyoriDownloadSettingsGroups
                .flatMap(KiyoriDownloadSettingsGroupSpec::entries)
                .filter { entry ->
                    entry.dependency == KiyoriDownloadSettingsDependency.ALWAYS
                }
                .map(KiyoriDownloadSettingsEntrySpec::title),
        )
        val systemSettings = BrowserDownloadSettings(defaultEngine = BrowserDownloadEngine.SYSTEM)
        val internalSettings =
            BrowserDownloadSettings(defaultEngine = BrowserDownloadEngine.INTERNAL)
        kiyoriDownloadSettingsGroups
            .flatMap(KiyoriDownloadSettingsGroupSpec::entries)
            .forEach { entry ->
                assertTrue(isDownloadSettingEnabled(entry, internalSettings))
                assertEquals(
                    entry.dependency == KiyoriDownloadSettingsDependency.ALWAYS,
                    isDownloadSettingEnabled(entry, systemSettings),
                )
            }
        assertEquals("应用下载目录", downloadDirectoryLabel(internalSettings))
        assertEquals(
            "公开下载目录",
            downloadDirectoryLabel(
                internalSettings.copy(autoTransferToPublicDirectory = true),
            ),
        )
        assertEquals(
            "视频",
            downloadDirectoryLabel(
                internalSettings.copy(
                    customDirectoryUri = "content://tree/video",
                    customDirectoryName = "视频",
                ),
            ),
        )
        assertEquals("系统下载目录", downloadDirectoryLabel(systemSettings))
        assertEquals("任意网络", downloadNetworkPolicyLabel(BrowserDownloadNetworkPolicy.ANY))
        assertEquals(
            "仅非计费网络",
            downloadNetworkPolicyLabel(BrowserDownloadNetworkPolicy.UNMETERED),
        )
        val networkEntry =
            kiyoriDownloadSettingsGroups
                .flatMap(KiyoriDownloadSettingsGroupSpec::entries)
                .single { entry -> entry.action == KiyoriDownloadSettingsAction.SELECT_NETWORK_POLICY }
        assertEquals(
            "仅非计费网络",
            downloadSettingValue(
                networkEntry,
                internalSettings.copy(networkPolicy = BrowserDownloadNetworkPolicy.UNMETERED),
            ),
        )
    }

    @Test
    fun `player settings expose only capabilities owned by PlayerSettingsStore`() {
        assertEquals(
            listOf(5, 5, 7, 3, 3, 3),
            kiyoriPlayerSettingsGroups.map { group -> group.entries.size },
        )
        assertEquals(
            listOf(
                "默认视频播放器",
                "默认播放倍速",
                "记忆播放倍速",
                "自动播放下一集",
                "队列播完后",
                "记忆超分模式",
                "默认超分模式",
                "记忆插帧模式",
                "默认插帧模式",
                "插帧高级参数",
                "双击手势",
                "双击跳转时长",
                "长按加速",
                "按钮跳转时长",
                "精确进度定位",
                "显示章节进度条",
                "进度条缩略图预览",
                "在线播放缓存",
                "截图保存位置",
                "视频下载位置",
                "跟随重力自动旋转",
                "退出全屏后",
                "切到后台时",
                "解码方式",
                "渲染预设",
                "渲染引擎",
            ),
            kiyoriPlayerSettingsGroups
                .flatMap(KiyoriPlayerSettingsGroupSpec::entries)
                .map(KiyoriPlayerSettingsEntrySpec::title),
        )
        assertEquals(
            mapOf(
                "默认视频播放器" to KiyoriPlayerSettingsAction.SELECT_DEFAULT_VIDEO_PLAYER,
                "默认播放倍速" to KiyoriPlayerSettingsAction.SELECT_DEFAULT_SPEED,
                "记忆播放倍速" to
                    KiyoriPlayerSettingsAction.TOGGLE_REMEMBER_PLAYBACK_SPEED,
                "自动播放下一集" to KiyoriPlayerSettingsAction.TOGGLE_AUTO_PLAY_NEXT,
                "队列播完后" to KiyoriPlayerSettingsAction.SELECT_QUEUE_END_BEHAVIOR,
                "记忆超分模式" to KiyoriPlayerSettingsAction.TOGGLE_REMEMBER_ANIME4K,
                "默认超分模式" to KiyoriPlayerSettingsAction.SELECT_DEFAULT_ANIME4K,
                "记忆插帧模式" to
                    KiyoriPlayerSettingsAction.TOGGLE_REMEMBER_FRAME_INTERPOLATION,
                "默认插帧模式" to
                    KiyoriPlayerSettingsAction.SELECT_DEFAULT_FRAME_INTERPOLATION,
                "插帧高级参数" to
                    KiyoriPlayerSettingsAction.OPEN_FRAME_INTERPOLATION_ADVANCED,
                "双击手势" to KiyoriPlayerSettingsAction.SELECT_DOUBLE_TAP_ACTION,
                "双击跳转时长" to
                    KiyoriPlayerSettingsAction.SELECT_DOUBLE_TAP_SEEK_STEP,
                "长按加速" to
                    KiyoriPlayerSettingsAction.TOGGLE_LONG_PRESS_SPEED_BOOST,
                "按钮跳转时长" to KiyoriPlayerSettingsAction.SELECT_SEEK_STEP,
                "精确进度定位" to KiyoriPlayerSettingsAction.TOGGLE_PRECISE_SEEKING,
                "显示章节进度条" to KiyoriPlayerSettingsAction.TOGGLE_CHAPTER_BAR,
                "进度条缩略图预览" to
                    KiyoriPlayerSettingsAction.TOGGLE_SEEKBAR_THUMBNAIL,
                "在线播放缓存" to KiyoriPlayerSettingsAction.SELECT_NETWORK_CACHE_POLICY,
                "截图保存位置" to
                    KiyoriPlayerSettingsAction.SELECT_SCREENSHOT_DIRECTORY,
                "视频下载位置" to
                    KiyoriPlayerSettingsAction.SELECT_VIDEO_DOWNLOAD_DIRECTORY,
                "跟随重力自动旋转" to
                    KiyoriPlayerSettingsAction.TOGGLE_FOLLOW_GRAVITY_ROTATION,
                "退出全屏后" to
                    KiyoriPlayerSettingsAction.SELECT_FULLSCREEN_EXIT_BEHAVIOR,
                "切到后台时" to KiyoriPlayerSettingsAction.SELECT_BACKGROUND_BEHAVIOR,
                "解码方式" to KiyoriPlayerSettingsAction.SELECT_DECODER_BACKEND,
                "渲染预设" to KiyoriPlayerSettingsAction.SELECT_RENDERING_PROFILE,
                "渲染引擎" to KiyoriPlayerSettingsAction.SELECT_RENDERING_ENGINE,
            ),
            kiyoriPlayerSettingsGroups
                .flatMap(KiyoriPlayerSettingsGroupSpec::entries)
                .associate { entry -> entry.title to entry.action },
        )
        assertEquals(
            listOf(
                "播放与连播",
                "画质增强 · 超分与插帧",
                "手势与进度",
                "网络与存储",
                "窗口与后台",
                "解码与渲染（高级）",
            ),
            kiyoriPlayerSettingsGroups.map(KiyoriPlayerSettingsGroupSpec::title),
        )
    }

    @Test
    fun `system video player delegation uses shared file routing and excludes Kiyori`() {
        val source =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/feature/files/FileExternalOpen.kt",
            ).readText()

        assertTrue(source.contains("it.activityInfo.packageName != context.packageName"))
        assertTrue(source.contains("queryIntentActivities(base, PackageManager.MATCH_DEFAULT_ONLY)"))
        assertTrue(source.contains("setComponent(ComponentName(info.activityInfo.packageName, info.activityInfo.name))"))
        assertTrue(source.contains("Intent.EXTRA_INITIAL_INTENTS"))
        assertTrue(source.contains("Intent.FLAG_GRANT_READ_URI_PERMISSION"))
        assertTrue(source.contains("ClipData.newRawUri(name, uri)"))
        assertTrue(source.contains("check(targets.isNotEmpty())"))
        val host = repositoryFile(
            "apps/android/src/main/java/com/kiyori/feature/files/FileManagerContentHost.kt",
        ).readText()
        assertTrue(host.contains("current.defaultVideoPlayer == PlayerDefaultVideoPlayer.SYSTEM"))
        assertTrue(host.contains("FileManagerOpenKind.SYSTEM -> openFileInOtherApp"))
    }

    @Test
    fun `browser settings expose only verified capabilities`() {
        assertEquals(
            listOf(4, 4, 3, 2, 1, 5, 3),
            kiyoriBrowserSettingsGroups.map { group -> group.entries.size },
        )
        assertEquals(
            listOf(
                "允许用户脚本",
                "扩展中心",
                "扩展权限与网站范围",
                "脚本诊断与日志",
                "网页主页",
                "返回不重载",
                "滑屏前进后退",
                "搜索引擎切换条",
                "恢复上次的搜索结果",
                "询问是否恢复页面",
                "保留多窗口",
                "强制页面缩放",
                "网页文字大小",
                "长按网页元素菜单",
                "允许网页打开应用",
                "允许网页获取位置",
                "自动保存和填充网站密码",
                "网站密码管理",
                "清除网站 Cookie",
                "搜索栏嗅探入口",
                "自动悬浮播放",
                "自动悬浮最小时长",
            ),
            kiyoriBrowserSettingsGroups
                .flatMap(KiyoriBrowserSettingsGroupSpec::entries)
                .map(KiyoriBrowserSettingsEntrySpec::title),
        )
        assertEquals(
            mapOf(
                "允许用户脚本" to
                    KiyoriBrowserSettingsAction.TOGGLE_USER_SCRIPTS_ALLOWED,
                "扩展中心" to
                    KiyoriBrowserSettingsAction.OPEN_PLUGIN_CENTER,
                "扩展权限与网站范围" to
                    KiyoriBrowserSettingsAction.OPEN_PLUGIN_PERMISSIONS,
                "脚本诊断与日志" to
                    KiyoriBrowserSettingsAction.OPEN_PLUGIN_DIAGNOSTICS,
                "网页主页" to
                    KiyoriBrowserSettingsAction.OPEN_HOME_CUSTOMIZATION,
                "返回不重载" to
                    KiyoriBrowserSettingsAction.TOGGLE_RETURN_WITHOUT_RELOAD,
                "滑屏前进后退" to
                    KiyoriBrowserSettingsAction.TOGGLE_SWIPE_HISTORY_NAVIGATION,
                "搜索引擎切换条" to
                    KiyoriBrowserSettingsAction.TOGGLE_SEARCH_ENGINE_QUICK_SWITCH_BAR,
                "恢复上次的搜索结果" to
                    KiyoriBrowserSettingsAction.TOGGLE_RESTORE_LAST_SEARCH_RESULT,
                "询问是否恢复页面" to
                    KiyoriBrowserSettingsAction.TOGGLE_ASK_BEFORE_RESTORING_PAGES,
                "保留多窗口" to
                    KiyoriBrowserSettingsAction.TOGGLE_RETAIN_MULTIPLE_WINDOWS,
                "强制页面缩放" to
                    KiyoriBrowserSettingsAction.TOGGLE_FORCE_PAGE_ZOOM,
                "网页文字大小" to
                    KiyoriBrowserSettingsAction.OPEN_WEB_TEXT_SIZE,
                "长按网页元素菜单" to
                    KiyoriBrowserSettingsAction.TOGGLE_WEB_ELEMENT_LONG_PRESS_MENU,
                "允许网页打开应用" to
                    KiyoriBrowserSettingsAction.TOGGLE_WEB_PAGE_OPEN_APP,
                "允许网页获取位置" to
                    KiyoriBrowserSettingsAction.TOGGLE_WEB_PAGE_GEOLOCATION,
                "自动保存和填充网站密码" to
                    KiyoriBrowserSettingsAction.TOGGLE_WEBSITE_PASSWORD_SAVING,
                "网站密码管理" to
                    KiyoriBrowserSettingsAction.OPEN_PASSWORD_MANAGER,
                "清除网站 Cookie" to
                    KiyoriBrowserSettingsAction.CLEAR_COOKIES,
                "搜索栏嗅探入口" to
                    KiyoriBrowserSettingsAction.TOGGLE_SEARCH_BAR_SNIFFER_ENTRY,
                "自动悬浮播放" to
                    KiyoriBrowserSettingsAction.TOGGLE_AUTOMATIC_FLOATING_PLAYBACK,
                "自动悬浮最小时长" to
                    KiyoriBrowserSettingsAction
                        .SELECT_AUTOMATIC_FLOATING_MINIMUM_DURATION,
            ),
            kiyoriBrowserSettingsGroups
                .flatMap(KiyoriBrowserSettingsGroupSpec::entries)
                .associate { entry -> entry.title to entry.action },
        )
        assertEquals(
            listOf(
                "网页扩展与脚本",
                "主页与导航",
                "启动与窗口",
                "网页显示",
                "网页交互",
                "网站权限与数据",
                "音视频嗅探",
            ),
            kiyoriBrowserSettingsGroups.map(KiyoriBrowserSettingsGroupSpec::title),
        )
        assertTrue(
            kiyoriBrowserSettingsGroups.all { group ->
                group.description.isNotBlank() &&
                    group.entries.all { entry -> entry.description.isNotBlank() }
            },
        )
        val initialBrowserSettings = FRESH_INSTALL_BROWSER_SETTINGS
        assertEquals("https://web.gotab.cn/", initialBrowserSettings.homeUrl)
        assertEquals(BrowserHomeMode.CUSTOM_URL, initialBrowserSettings.homeMode)
        assertEquals("https://web.gotab.cn/", initialBrowserSettings.customHomeUrl)
        assertTrue(initialBrowserSettings.returnWithoutReloadEnabled)
        assertTrue(initialBrowserSettings.forcePageZoomEnabled)
        assertTrue(initialBrowserSettings.websitePasswordSavingEnabled)
        assertTrue(initialBrowserSettings.webElementLongPressMenuEnabled)
        assertFalse(initialBrowserSettings.swipeHistoryNavigationEnabled)
        assertTrue(initialBrowserSettings.searchEngineQuickSwitchBarEnabled)
        assertFalse(initialBrowserSettings.restoreLastSearchResultEnabled)
        assertFalse(initialBrowserSettings.askBeforeRestoringPagesEnabled)
        assertFalse(initialBrowserSettings.retainMultipleWindowsEnabled)
        assertTrue(initialBrowserSettings.siteSettingsRules.isEmpty())
        val browserSettings = WebSessionBrowserSettings(homeUrl = "https://example.com/home")
        val entries =
            kiyoriBrowserSettingsGroups.flatMap(KiyoriBrowserSettingsGroupSpec::entries)
        assertEquals(22, entries.size)
        assertEquals(
            listOf(4, 4, 3, 2, 1, 5, 3),
            kiyoriBrowserSettingsGroups.map { group -> group.entries.size },
        )
        assertFalse(entries.any { it.title.contains("广告拦截") })
        assertEquals(KiyoriSettingsHomeAction.OPEN_AD_BLOCK_SETTINGS,
            kiyoriSettingsHomeGroups.flatten().single { it.title == "广告拦截器" }.action)
        assertTrue(
            browserSettingToggleValue(
                entry = entries.single { entry -> entry.title == "长按网页元素菜单" },
                settings = browserSettings,
                userscriptState = WebSessionUserscriptUiState(),
            ),
        )
        assertFalse(
            browserSettingToggleValue(
                entry =
                    entries.single {
                        entry -> entry.title == "自动保存和填充网站密码"
                    },
                settings = browserSettings.copy(websitePasswordSavingEnabled = false),
                userscriptState = WebSessionUserscriptUiState(),
            ),
        )
        listOf(
            "滑屏前进后退",
            "恢复上次的搜索结果",
            "询问是否恢复页面",
            "保留多窗口",
        ).forEach { title ->
            assertFalse(
                browserSettingToggleValue(
                    entry = entries.single { entry -> entry.title == title },
                    settings = browserSettings,
                    userscriptState = WebSessionUserscriptUiState(),
                ),
            )
        }
        assertTrue(
            browserSettingToggleValue(
                entry = entries.single { entry -> entry.title == "搜索引擎切换条" },
                settings = browserSettings,
                userscriptState = WebSessionUserscriptUiState(),
            ),
        )
        assertEquals(
            "自定义网址 · example.com/home",
            browserSettingValue(
                entries.single { entry -> entry.title == "网页主页" },
                browserSettings,
            ),
        )
        assertEquals(
            "1 个扩展 · 0 个脚本",
            browserSettingValue(
                entries.single { entry -> entry.title == "扩展中心" },
                browserSettings,
            ),
        )
        assertEquals(
            "运行环境不可用 · 0 条保留日志",
            browserSettingValue(
                entries.single { entry -> entry.title == "脚本诊断与日志" },
                browserSettings,
            ),
        )
        assertEquals(
            "默认 · 100%",
            browserSettingValue(
                entries.single { entry -> entry.title == "网页文字大小" },
                browserSettings,
            ),
        )
        assertEquals(
            "3 项",
            browserSettingValue(
                entry =
                    entries.single { entry -> entry.title == "网站密码管理" },
                settings = browserSettings,
                savedCredentialCount = 3,
            ),
        )
        assertEquals(
            "不可用",
            browserSettingValue(
                entry =
                    entries.single { entry -> entry.title == "网站密码管理" },
                settings = browserSettings,
                savedCredentialCount = 3,
                credentialVaultAvailable = false,
            ),
        )
        assertEquals(
            "解锁中",
            browserSettingValue(
                entry =
                    entries.single { entry -> entry.title == "网站密码管理" },
                settings = browserSettings,
                savedCredentialCount = 3,
                credentialVaultLoading = true,
                credentialVaultAvailable = false,
            ),
        )
        val durationEntry =
            entries.single {
                it.action ==
                    KiyoriBrowserSettingsAction.SELECT_AUTOMATIC_FLOATING_MINIMUM_DURATION
            }
        assertEquals(
            "1 分钟",
            browserSettingValue(durationEntry, browserSettings),
        )
        assertTrue(
            isBrowserSettingRuntimeEnabled(
                entry = durationEntry,
                userscriptState = WebSessionUserscriptUiState(),
                settings = browserSettings,
            ),
        )
        assertFalse(
            isBrowserSettingRuntimeEnabled(
                entry = durationEntry,
                userscriptState = WebSessionUserscriptUiState(),
                settings = browserSettings.copy(automaticFloatingPlaybackEnabled = false),
            ),
        )
        val selection =
            automaticFloatingMinimumDurationSelection(
                settings = browserSettings,
                onSelect = {},
                onCustom = {},
            )
        assertEquals(
            listOf(
                "30 秒",
                "1 分钟",
                "3 分钟",
                "5 分钟",
                "10 分钟",
                "30 分钟",
                "60 分钟",
                "自定义时长",
            ),
            selection.options.map(KiyoriSettingsSelectionOption::label),
        )
        assertEquals("1 分钟", selection.currentValue)
        assertEquals(60_000L, parseAutomaticFloatingDurationSeconds("60"))
        assertEquals(90_000L, parseAutomaticFloatingDurationSeconds("90"))
        assertEquals(null, parseAutomaticFloatingDurationSeconds("0"))
        assertEquals(null, parseAutomaticFloatingDurationSeconds("86401"))
        assertEquals("1 分 30 秒", formatAutomaticFloatingMinimumDuration(90_000L))
        assertEquals("默认 · 100%", formatWebTextZoomPercent(100))
        assertEquals("135%", formatWebTextZoomPercent(135))
        assertEquals("空白页", formatBrowserHomeUrl("about:blank"))
        assertEquals(
            "纯空白页",
            formatBrowserHomeSummary(
                WebSessionBrowserSettings(homeMode = BrowserHomeMode.BLANK),
            ),
        )
    }

    @Test
    fun `browser homepage accepts only the persisted runtime URL contract`() {
        assertTrue(isSupportedBrowserHomeUrl("about:blank"))
        assertTrue(isSupportedBrowserHomeUrl("https://example.com/path"))
        assertTrue(isSupportedBrowserHomeUrl("http://127.0.0.1:8080"))
        assertFalse(isSupportedBrowserHomeUrl("about:settings"))
        assertFalse(isSupportedBrowserHomeUrl("javascript:alert(1)"))
        assertFalse(isSupportedBrowserHomeUrl("file:///sdcard/index.html"))
    }

    @Test
    fun `minus one page preserves data cards and quick tool order`() {
        assertEquals(listOf("收藏", "书签", "历史", "下载"), kiyoriMinusOneDataItems.map(KiyoriMinusOneDataItem::title))
        assertTrue(kiyoriMinusOneDataItems.all { item -> item.count == 0 })
        assertEquals(
            listOf("收藏"),
            kiyoriMinusOneDataItems
                .filter { item -> item.action == KiyoriMinusOneDataAction.OPEN_FAVORITES_DRAWER }
                .map(KiyoriMinusOneDataItem::title),
        )
        assertEquals(
            listOf("下载"),
            kiyoriMinusOneDataItems
                .filter { item -> item.action == KiyoriMinusOneDataAction.OPEN_DOWNLOAD_DRAWER }
                .map(KiyoriMinusOneDataItem::title),
        )
        assertEquals(
            listOf("历史"),
            kiyoriMinusOneDataItems
                .filter { item -> item.action == KiyoriMinusOneDataAction.OPEN_HISTORY_DRAWER }
                .map(KiyoriMinusOneDataItem::title),
        )
        assertEquals(
            listOf("新版", "手册", "版本", "搜索", "工具箱", "清理", "备份", "退出"),
            kiyoriMinusOneQuickTools.map(KiyoriMinusOneQuickTool::title),
        )
        assertEquals(
            listOf(
                WebSessionBrowserMenuTone.ADD_BOOKMARK,
                WebSessionBrowserMenuTone.BOOKMARKS,
                WebSessionBrowserMenuTone.HISTORY,
                WebSessionBrowserMenuTone.DOWNLOADS,
            ),
            kiyoriMinusOneDataItems.map(KiyoriMinusOneDataItem::tone),
        )
        assertEquals(
            listOf(
                KiyoriIconRole.VIDEO,
                KiyoriIconRole.MEMORY,
                KiyoriIconRole.LINK,
                KiyoriIconRole.BROWSER,
                KiyoriIconRole.FOLDER,
                KiyoriIconRole.DOWNLOAD,
                KiyoriIconRole.BACKUP,
                KiyoriIconRole.DANGER,
            ),
            kiyoriMinusOneQuickTools.map(KiyoriMinusOneQuickTool::role),
        )
        // “新版 / 手册 / 版本”是保留入口，只有其余五项产生导航。
        assertEquals(
            listOf(
                KiyoriMinusOneQuickToolAction.NONE,
                KiyoriMinusOneQuickToolAction.NONE,
                KiyoriMinusOneQuickToolAction.NONE,
                KiyoriMinusOneQuickToolAction.OPEN_WEB_SEARCH,
                KiyoriMinusOneQuickToolAction.OPEN_TOOLBOX,
                KiyoriMinusOneQuickToolAction.OPEN_DATA_CLEANUP,
                KiyoriMinusOneQuickToolAction.OPEN_DATA_BACKUP,
                KiyoriMinusOneQuickToolAction.EXIT_APP,
            ),
            kiyoriMinusOneQuickTools.map(KiyoriMinusOneQuickTool::action),
        )
        assertEquals(
            kiyoriMinusOneQuickTools.size,
            kiyoriMinusOneQuickTools.map(KiyoriMinusOneQuickTool::role).toSet().size,
        )
    }

    @Test
    fun `file page categories retain real counts and shortcuts point to directories`() {
        assertEquals(
            listOf("图片", "视频", "音频", "文档", "安装包", "压缩包"),
            kiyoriFileCategoryItems.map(KiyoriFileEntryItem::title),
        )
        assertEquals(
            listOf("下载", "相机", "截屏", "文档目录"),
            defaultFileHomeShortcuts("/storage/emulated/0").map { it.title },
        )
        assertTrue(
            defaultFileHomeShortcuts("/storage/emulated/0").all { !it.application && it.target.startsWith("/storage/emulated/0/") },
        )
        // 未出现的分类计数为零，已出现的分类使用同一快照计数。
        assertEquals("128项", kiyoriFileCategoryItems(mapOf(com.kiyori.capability.files.FileManagerCategory.IMAGE to 128)).first().count)
        assertTrue(kiyoriFileCategoryItems(mapOf(com.kiyori.capability.files.FileManagerCategory.IMAGE to 128)).drop(1).all { item -> item.count == "0项" })
        val categories = com.kiyori.capability.files.FileManagerCategory.entries
        val counts = categories.associateWith { it.ordinal + 1 }
        val rows = kiyoriFileCategoryItems(counts)
        assertEquals(categories.toList(), rows.map { it.category })
        assertEquals(listOf("1项", "2项", "3项", "4项", "5项", "6项"), rows.map { it.count })
    }

    @Test
    fun `file page storage rows expose internal storage Linux workspace and recycle bin in order`() {
        val rows = kiyoriFileStorageRowItems("/storage/emulated/0", "/storage/emulated/0/Download/Kiyori/workspace", "/workspace")
        assertEquals(
            listOf(
                KiyoriFileStorageKind.INTERNAL, KiyoriFileStorageKind.LINUX,
                KiyoriFileStorageKind.ANDROID_WORKSPACE, KiyoriFileStorageKind.LINUX_WORKSPACE, KiyoriFileStorageKind.RECYCLE_BIN,
            ),
            rows.map(KiyoriFileStorageRowItem::kind),
        )
        assertEquals(listOf("内部存储", "Linux", "Android 工作区", "Linux 工作区", "回收站"), rows.map(KiyoriFileStorageRowItem::title))
        assertEquals(listOf(true, false, false, false, true), rows.map(KiyoriFileStorageRowItem::fixed))
        assertEquals(rows.size, rows.map(KiyoriFileStorageRowItem::storageId).toSet().size)
    }

    @Test
    fun `fixed storage rows survive hiding while Linux and workspace can be toggled off and back on`() {
        val rows = kiyoriFileStorageRowItems("/storage/emulated/0", "/storage/emulated/0/Download/Kiyori/workspace", "/workspace")
        val linux = rows.single { it.kind == KiyoriFileStorageKind.LINUX }
        val workspaces = rows.filter { it.isWorkspace }

        assertEquals(rows, kiyoriVisibleFileStorageRowItems(rows, FileManagerSettings()))

        val linuxHidden = kiyoriVisibleFileStorageRowItems(rows, FileManagerSettings(drawerHidden = setOf(linux.storageId)))
        assertEquals(
            listOf(KiyoriFileStorageKind.INTERNAL, KiyoriFileStorageKind.ANDROID_WORKSPACE, KiyoriFileStorageKind.LINUX_WORKSPACE, KiyoriFileStorageKind.RECYCLE_BIN),
            linuxHidden.map(KiyoriFileStorageRowItem::kind),
        )

        val everyoneHidden = kiyoriVisibleFileStorageRowItems(rows, FileManagerSettings(drawerHidden = workspaces.map { it.storageId }.toSet() + linux.storageId))
        assertEquals(
            listOf(KiyoriFileStorageKind.INTERNAL, KiyoriFileStorageKind.RECYCLE_BIN),
            everyoneHidden.map(KiyoriFileStorageRowItem::kind),
        )

        // 固定入口即使意外出现在隐藏集合中也必须继续展示。
        val fixedEntry = rows.single { it.kind == KiyoriFileStorageKind.INTERNAL }
        assertTrue(fixedEntry in kiyoriVisibleFileStorageRowItems(rows, FileManagerSettings(drawerHidden = setOf(fixedEntry.storageId))))
    }

    @Test
    fun `default workspace path falls back only when unconfigured`() {
        assertEquals(
            "/storage/emulated/0/Download/Kiyori/workspace",
            kiyoriDefaultWorkspacePath("", "/storage/emulated/0/Download/Kiyori/workspace"),
        )
        assertEquals(
            "/custom/workspace",
            kiyoriDefaultWorkspacePath("/custom/workspace", "/storage/emulated/0/Download/Kiyori/workspace"),
        )
    }

    @Test
    fun `legal documents and file manager own opaque inset-aware roots`() {
        val legalDocumentsSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/feature/agreement/screens/KiyoriAgreementScreen.kt",
            ).readText()
        val legalDocumentsBlock =
            legalDocumentsSource
                .substringAfter("internal fun KiyoriLegalDocumentsScreen(")
                .substringBefore("internal fun KiyoriAgreementDocumentScreen(")
        assertTrue(
            legalDocumentsBlock.contains(
                ".background(MaterialTheme.colorScheme.background)",
            ),
        )
        assertTrue(
            legalDocumentsBlock.contains(
                ".windowInsetsPadding(WindowInsets.safeDrawing)",
            ),
        )
        assertTrue(legalDocumentsSource.contains("internal fun KiyoriLegalDocumentScreen("))
        assertTrue(legalDocumentsSource.contains("document: KiyoriLegalDocument"))
        assertTrue(legalDocumentsSource.contains("KiyoriCollapsingSettingsPage("))
        assertTrue(
            legalDocumentsSource.contains(
                "KiyoriScrollHandle(",
            ),
        )

        val fileManagerSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/feature/files/FileManagerScreen.kt",
            ).readText()
        val fileManagerRoot =
            fileManagerSource
                .substringAfter("fun FileManagerScreen(")
                .substringBefore("// 标签栏")
        assertTrue(
            fileManagerRoot.contains(
                ".background(MaterialTheme.colorScheme.background)",
            ),
        )
        val fileManagerChromeSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/feature/files/components/FileManagerChrome.kt",
            ).readText()
        assertTrue(fileManagerChromeSource.contains("windowInsets = WindowInsets.statusBars"))
        assertTrue(fileManagerChromeSource.contains("KiyoriBottomBarRow {"))
        val bottomBarSource = repositoryFile(
            "apps/android/src/main/java/com/kiyori/ui/components/KiyoriBottomBar.kt",
        ).readText()
        assertTrue(bottomBarSource.contains("WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)"))
        assertTrue(bottomBarSource.contains(".windowInsetsPadding(windowInsets)"))
        assertFalse(
            fileManagerRoot.contains(
                ".windowInsetsPadding(WindowInsets.safeDrawing)",
            ),
        )
    }

    @Test
    fun `more features routes split the legal documents and open source inventory`() {
        assertEquals(
            listOf(
                KiyoriSettingsRoute.PERMISSIONS,
                KiyoriSettingsRoute.STORAGE_PATHS,
                KiyoriSettingsRoute.NETWORK_PROXY,
                KiyoriSettingsRoute.LOG_CONSOLE,
                KiyoriSettingsRoute.OPEN_SOURCE_LICENSES,
                KiyoriSettingsRoute.USER_AGREEMENT,
                KiyoriSettingsRoute.PRIVACY_POLICY,
                KiyoriSettingsRoute.ONBOARDING_REVIEW,
            ),
            kiyoriMoreFeaturesSettingsGroups
                .flatMap(KiyoriMoreFeaturesSettingsGroupSpec::entries)
                .map { entry ->
                    when (entry.action) {
                        KiyoriMoreFeaturesSettingsAction.OPEN_PERMISSIONS ->
                            KiyoriSettingsRoute.PERMISSIONS
                        KiyoriMoreFeaturesSettingsAction.OPEN_STORAGE_PATHS ->
                            KiyoriSettingsRoute.STORAGE_PATHS
                        KiyoriMoreFeaturesSettingsAction.OPEN_NETWORK_PROXY ->
                            KiyoriSettingsRoute.NETWORK_PROXY
                        KiyoriMoreFeaturesSettingsAction.OPEN_LOG_CONSOLE ->
                            KiyoriSettingsRoute.LOG_CONSOLE
                        KiyoriMoreFeaturesSettingsAction.OPEN_OPEN_SOURCE ->
                            KiyoriSettingsRoute.OPEN_SOURCE_LICENSES
                        KiyoriMoreFeaturesSettingsAction.OPEN_USER_AGREEMENT ->
                            KiyoriSettingsRoute.USER_AGREEMENT
                        KiyoriMoreFeaturesSettingsAction.OPEN_PRIVACY_POLICY ->
                            KiyoriSettingsRoute.PRIVACY_POLICY
                        KiyoriMoreFeaturesSettingsAction.OPEN_ONBOARDING_REVIEW ->
                            KiyoriSettingsRoute.ONBOARDING_REVIEW
                    }
                },
        )
    }

    private fun repositoryFile(relativePath: String): File {
        var current: File? =
            File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        repeat(4) {
            val candidate = current?.let { directory -> File(directory, relativePath) }
            if (candidate?.isFile == true) {
                return candidate
            }
            current = current?.parentFile
        }
        throw AssertionError("Repository file not found: $relativePath")
    }
}
