package com.kiyori.ui.components

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kiyori.app.ai.shell.NetworkProxySegmentedMode
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.resolveKiyoriColorScheme
import com.kiyori.platform.network.KiyoriNetworkConnectionMode
import com.kiyori.ui.components.settings.KiyoriSettingsInfoRow
import com.kiyori.ui.components.settings.KiyoriSettingsNavRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiyoriDshLayoutTest {
    @get:Rule val rule = createComposeRule()

    private fun render(scale: Float = 1f, content: @Composable () -> Unit) {
        rule.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) {
                KiyoriSettingsTheme {
                    CompositionLocalProvider(LocalDensity provides Density(2f, scale)) { content() }
                }
            }
        }
    }

    private fun bounds(text: String) =
        rule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    @Test
    fun compactInfoAndWideTrailingControlUseActualRemainingWidth() {
        render {
            Column(Modifier.width(320.dp)) {
                KiyoriSettingsInfoRow(label = "版本", value = "0.1.0")
                KiyoriSettingsNavRow(
                    title = "下载路径",
                    value = "Documents",
                    trailing = { Box(Modifier.width(168.dp)) },
                )
            }
        }
        val version = bounds("0.1.0")
        assertEquals(bounds("版本").center.y, version.center.y, 2f)
        assertEquals((320 - 16) * 2f, version.right, 2f)
        assertTrue(bounds("Documents").top >= bounds("下载路径").bottom)
    }

    @Test
    fun narrowLayoutAtDoubleFontSizeStacksAndPreservesLongValue() {
        val path = "/storage/emulated/0/Download/项目目录"
        render(2f) {
            Column(Modifier.width(280.dp)) {
                KiyoriSettingsInfoRow("工作区", path, mono = true)
                KiyoriSettingsNavRow(title = "模型", value = "Gemini Advanced", onClick = {})
            }
        }
        assertTrue(bounds(path).top >= bounds("工作区").bottom)
        assertTrue(bounds(path).height > bounds("工作区").height)
        assertTrue(bounds("Gemini Advanced").top >= bounds("模型").bottom)
    }

    @Test
    fun legacyProxySelectionIsVisibleAndOnlyNewEnabledSelectionDispatches() {
        val enabled = mutableStateOf(true)
        val selections = mutableListOf<KiyoriNetworkConnectionMode>()
        render {
            NetworkProxySegmentedMode(KiyoriNetworkConnectionMode.PROXY, enabled.value) { selections.add(it) }
        }
        rule.onNodeWithText("全局").assertIsSelected().assertHeightIsAtLeast(48.dp).performClick()
        rule.onNodeWithText("直连").performClick()
        rule.runOnIdle { enabled.value = false }
        rule.onNodeWithText("规则").assertIsNotEnabled()
        rule.onNodeWithText("全局").assertIsSelected().assertIsNotEnabled()
        assertEquals(listOf(KiyoriNetworkConnectionMode.DIRECT), selections)
    }
}
