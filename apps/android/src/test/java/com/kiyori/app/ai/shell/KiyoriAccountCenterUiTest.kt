package com.kiyori.app.ai.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Security
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.resolveKiyoriColorScheme
import com.kiyori.platform.accounts.kiyori.AccountView
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Offline visual smoke for the unified grouped account directory and detail heroes.
 *
 * The screenshots are written under the module build directory for local review and are not
 * committed evidence of device acceptance.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "zh-rCN-w320dp-h900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiyoriAccountCenterUiTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun unifiedDirectoryGroupsKeepAllServicesReadableAndClickableAtLargeFont() {
        var clicked = ""
        rule.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) {
                KiyoriSettingsTheme {
                    CompositionLocalProvider(LocalDensity provides Density(2f, 1.5f)) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .kiyoriMistBackdrop(kiyoriMistBackdropColors())
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 12.dp),
                        ) {
                            KiyoriAccountCompactIdentityCard(
                                view = AccountView(
                                    configured = true,
                                    nickname = "雾岛清野",
                                    username = "kiyori_artisan",
                                    uid = "1048576",
                                    state = "active_online",
                                    plan = "专业版订阅",
                                ),
                                onClick = { clicked = "kiyori" },
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                            KiyoriAccountDirectoryGroup(title = "AI 与引擎") {
                                KiyoriAccountDirectoryRow(
                                    title = "Codex",
                                    subtitle = "OpenAI 客户端授权与额度",
                                    statusText = "1 个账号",
                                    statusStyle = AccountBadgeStyle.SUCCESS,
                                    painter = painterResource(R.drawable.ic_account_openai),
                                    iconTone = KiyoriSemanticTone.GREEN,
                                    onClick = { clicked = "codex" },
                                )
                                KiyoriAccountDirectoryDivider()
                                KiyoriAccountDirectoryRow(
                                    title = "Antigravity",
                                    subtitle = "使用 Google 账号登录官方运行时",
                                    statusText = "等待授权",
                                    statusStyle = AccountBadgeStyle.WARNING,
                                    icon = Icons.Outlined.RocketLaunch,
                                    iconTone = KiyoriSemanticTone.PURPLE,
                                    onClick = { clicked = "google" },
                                )
                                KiyoriAccountDirectoryDivider()
                                KiyoriAccountDirectoryRow(
                                    title = "DeepSeek Harness",
                                    subtitle = "本机运行时配对与官方 API",
                                    statusText = "未配对",
                                    statusStyle = AccountBadgeStyle.NEUTRAL,
                                    painter = painterResource(R.drawable.ic_account_deepseek),
                                    iconTone = KiyoriSemanticTone.BLUE,
                                    onClick = { clicked = "deepseek" },
                                )
                                KiyoriAccountDirectoryDivider()
                                KiyoriAccountDirectoryRow(
                                    title = "豆包",
                                    subtitle = "语音转文字与语音朗读",
                                    statusText = "未连接",
                                    statusStyle = AccountBadgeStyle.NEUTRAL,
                                    icon = Icons.Outlined.RecordVoiceOver,
                                    iconTone = KiyoriSemanticTone.CYAN,
                                    onClick = { clicked = "doubao" },
                                )
                            }
                            KiyoriAccountDirectoryGroup(title = "应用服务") {
                                KiyoriAccountDirectoryRow(
                                    title = "GitHub",
                                    subtitle = "扩展市场发布、管理与通知",
                                    statusText = "已连接",
                                    statusStyle = AccountBadgeStyle.SUCCESS,
                                    icon = Icons.Outlined.Code,
                                    iconTone = KiyoriSemanticTone.BLUE,
                                    onClick = { clicked = "github" },
                                )
                                KiyoriAccountDirectoryDivider()
                                KiyoriAccountDirectoryRow(
                                    title = "哔哩哔哩",
                                    subtitle = "影音栏目与 AI 工具多账号",
                                    statusText = "需重新授权",
                                    statusStyle = AccountBadgeStyle.WARNING,
                                    icon = Icons.Outlined.LiveTv,
                                    iconTone = KiyoriSemanticTone.PINK,
                                    onClick = { clicked = "bilibili" },
                                )
                                KiyoriAccountDirectoryDivider()
                                KiyoriAccountDirectoryRow(
                                    title = "Bangumi",
                                    subtitle = "番剧收藏与追番进度同步",
                                    statusText = "验证中",
                                    statusStyle = AccountBadgeStyle.NEUTRAL,
                                    icon = Icons.Outlined.Movie,
                                    iconTone = KiyoriSemanticTone.ORANGE,
                                    onClick = { clicked = "bangumi" },
                                )
                            }
                            KiyoriAccountFooterNote("各项服务凭据均独立加密保存在本机；切换默认账号不会影响已有对话。")
                        }
                    }
                }
            }
        }

        rule.onNodeWithText("雾岛清野").assertIsDisplayed()
        rule.onNodeWithText("UID：1048576").assertDoesNotExist()
        rule.onNodeWithText("专业版订阅").assertDoesNotExist()
        rule.onNodeWithText("@kiyori_artisan").assertDoesNotExist()
        rule.onNodeWithText("雾岛清野").performClick()
        assertEquals("kiyori", clicked)
        rule.onNodeWithText("Codex").assertIsDisplayed().performClick()
        assertEquals("codex", clicked)
        rule.onNodeWithText("Antigravity").performScrollTo().assertIsDisplayed().performClick()
        assertEquals("google", clicked)
        rule.onNodeWithText("DeepSeek Harness").performScrollTo().assertIsDisplayed().performClick()
        assertEquals("deepseek", clicked)
        saveScreenshot("account-center-root")
        rule.onNodeWithText("需重新授权").performScrollTo().assertIsDisplayed().performClick()
        assertEquals("bilibili", clicked)
        rule.onNodeWithText("Bangumi").performScrollTo().assertIsDisplayed().performClick()
        assertEquals("bangumi", clicked)
        saveScreenshot("account-center-services")
    }

    @Test
    fun accountDetailNavigationCardsAndPainterHeroExposeDistinctTargetsAndShareOneLayout() {
        var clicked = ""
        rule.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(true)) {
                KiyoriSettingsTheme {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .kiyoriMistBackdrop(kiyoriMistBackdropColors())
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ConnectedAccountDetailHero(
                            painter = painterResource(R.drawable.ic_account_openai),
                            iconTone = KiyoriSemanticTone.GREEN,
                            title = "Codex",
                            subtitle = "默认账号：Work · Team",
                            statusText = "1 个账号",
                            statusStyle = AccountBadgeStyle.SUCCESS,
                        )
                        ConnectedAccountDetailHero(
                            icon = Icons.Outlined.Code,
                            iconTone = KiyoriSemanticTone.BLUE,
                            title = "GitHub",
                            subtitle = "@kiyori-dev · 已连接",
                            statusText = "已连接",
                            statusStyle = AccountBadgeStyle.SUCCESS,
                        )
                        KiyoriAccountNavigationCard(
                            title = "设备与授权",
                            description = "管理卡密、套餐授权、设备与活跃会话",
                            icon = Icons.Outlined.Devices,
                            iconTone = KiyoriSemanticTone.BLUE,
                            onClick = { clicked = "access" },
                        )
                        KiyoriAccountNavigationCard(
                            title = "资料与安全",
                            description = "维护个人资料、登录方式与账号安全",
                            icon = Icons.Outlined.Security,
                            iconTone = KiyoriSemanticTone.CYAN,
                            onClick = { clicked = "security" },
                        )
                    }
                }
            }
        }

        rule.onNodeWithText("Codex").assertIsDisplayed()
        rule.onNodeWithText("设备与授权").assertIsDisplayed().performClick()
        assertEquals("access", clicked)
        rule.onNodeWithText("资料与安全").assertIsDisplayed().performClick()
        assertEquals("security", clicked)
        saveScreenshot("account-center-detail")
    }

    private fun saveScreenshot(name: String) {
        val image = rule.onRoot().captureToImage().asAndroidBitmap()
        assertTrue("screenshot must not be empty", image.width > 0 && image.height > 0)
        val output = File(requireNotNull(System.getProperty("kiyori.test.output")), "account-center-preview").apply { mkdirs() }
        FileOutputStream(File(output, "$name.png")).use { stream ->
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream)
        }
    }
}
