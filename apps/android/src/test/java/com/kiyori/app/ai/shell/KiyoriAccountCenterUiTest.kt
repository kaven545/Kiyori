package com.kiyori.app.ai.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriTheme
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
 * Offline visual smoke for the redesigned account directory.
 *
 * The screenshots are written under the module build directory for local review and are not
 * committed evidence of device acceptance. Real singleton owners, encrypted stores and IME
 * behavior are covered by their own tests and remain device/pending verification.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "zh-rCN-w320dp-h900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiyoriAccountCenterUiTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun platformRowsOpenProductsIndependentlyAtLargeFont() {
        val platform = com.kiyori.capability.accounts.AccountPlatform.OPENAI
        var opened = ""
        rule.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(true)) {
                KiyoriSettingsTheme {
                    CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                        PlatformCard(platform, com.kiyori.capability.accounts.ProductRegistry.groups.getValue(platform),
                            status = { "未连接" }, onOpen = { opened = it.name })
                    }
                }
            }
        }
        rule.onNodeWithText("Codex").assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals("CODEX", opened) }
        rule.onNodeWithText("ChatGPT").assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals("CHATGPT", opened) }
    }

    @Test
    fun accountCenterSummaryCardsStayReadableAndClickableAtNarrowWidthAndLargeFont() {
        var clicked = ""
        rule.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) {
                KiyoriSettingsTheme {
                    CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background)
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                            )
                            KiyoriConnectedAccountSummaryCard(
                                title = "GitHub",
                                subtitle = "@kiyori-dev",
                                statusText = "已连接",
                                statusStyle = AccountBadgeStyle.SUCCESS,
                                icon = Icons.Outlined.Security,
                                iconTone = KiyoriSemanticTone.BLUE,
                                onClick = { clicked = "github" },
                            )
                            KiyoriConnectedAccountSummaryCard(
                                title = "哔哩哔哩",
                                subtitle = "清野 · 登录已失效，需要重新登录",
                                statusText = "需重新登录",
                                statusStyle = AccountBadgeStyle.WARNING,
                                icon = Icons.Outlined.LiveTv,
                                iconTone = KiyoriSemanticTone.PINK,
                                onClick = { clicked = "bilibili" },
                            )
                            KiyoriConnectedAccountSummaryCard(
                                title = "豆包",
                                subtitle = "语音转文字与文字转语音共用登录态，凭据仅在本机加密保存",
                                statusText = "未连接",
                                statusStyle = AccountBadgeStyle.NEUTRAL,
                                icon = Icons.Outlined.RecordVoiceOver,
                                iconTone = KiyoriSemanticTone.CYAN,
                                onClick = { clicked = "doubao" },
                            )
                            KiyoriConnectedAccountSummaryCard(
                                title = "Bangumi",
                                subtitle = "与工具箱番剧共用账号，同步在番剧的我的页面管理",
                                statusText = "验证中",
                                statusStyle = AccountBadgeStyle.NEUTRAL,
                                icon = Icons.Outlined.Movie,
                                iconTone = KiyoriSemanticTone.ORANGE,
                                onClick = { clicked = "bangumi" },
                            )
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
        rule.onNodeWithText("需重新登录").assertIsDisplayed()
        rule.onNodeWithText("需重新登录").performClick()
        assertEquals("bilibili", clicked)
        rule.onNodeWithText("未连接").assertIsDisplayed()
        saveScreenshot("account-center-root")
    }

    @Test
    fun accountDetailNavigationCardsExposeDistinctTargetsAndShareOneLayout() {
        var clicked = ""
        rule.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(true)) {
                KiyoriSettingsTheme {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ConnectedAccountDetailHero(
                            icon = Icons.Outlined.Security,
                            iconTone = KiyoriSemanticTone.BLUE,
                            title = "GitHub 账号",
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

        rule.onNodeWithText("设备与授权").assertIsDisplayed().performClick()
        assertEquals("access", clicked)
        rule.onNodeWithText("资料与安全").assertIsDisplayed().performClick()
        assertEquals("security", clicked)
        saveScreenshot("account-center-detail")
    }

    private fun saveScreenshot(name: String) {
        val image = rule.onRoot().captureToImage().asAndroidBitmap()
        assertTrue("screenshot must not be empty", image.width > 0 && image.height > 0)
        val output = File("build/account-center-preview").apply { mkdirs() }
        FileOutputStream(File(output, "$name.png")).use { stream ->
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream)
        }
    }
}
