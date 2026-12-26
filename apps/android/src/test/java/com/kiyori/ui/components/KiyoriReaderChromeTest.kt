package com.kiyori.ui.components

import android.app.Application
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.kiyori.integration.reading.KiyoriReaderChrome
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class, qualifiers = "w320dp-h700dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiyoriReaderChromeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun readerUsesTheExactSettingsHomeColorBadge() {
        var showReader by mutableStateOf(false)
        compose.setContent { MaterialTheme {
            Box(Modifier.testTag("icon")) {
                if (showReader) KiyoriReaderChrome.SettingsIcon(Icons.Default.Settings)
                else KiyoriSettingsIconBadge(Icons.Default.Settings)
            }
        } }
        val home = compose.onNodeWithTag("icon").captureToImage().toPixelMap()
        // 使用同一像素位置，避免相邻控件的亚像素光栅化差异被误判成配色差异。
        compose.runOnIdle { showReader = true }
        compose.onNodeWithTag("icon").assertWidthIsEqualTo(32.dp).assertHeightIsEqualTo(32.dp)
        val reader = compose.onNodeWithTag("icon").captureToImage().toPixelMap()
        for (y in 0 until home.height) for (x in 0 until home.width) {
            assertEquals(home[x, y], reader[x, y])
        }
    }

    @Test fun sharedReaderSheetKeepsHeaderAndActionReachableAndFinishesExternalDismissal() {
        var visible by mutableStateOf(true)
        var mounted by mutableStateOf(true)
        var dismissed = 0
        var confirmed = 0
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                MaterialTheme {
                    if (mounted) KiyoriReaderChrome.Sheet(visible, { mounted = false; dismissed++ }, true) { dismiss ->
                        KiyoriDrawerScaffold("阅读选项", dismiss, footer = {
                            Button(onClick = { confirmed++ }) { Text("保存选项") }
                        }) {
                            repeat(30) { Text("阅读选项第 $it 项") }
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("阅读选项").assertIsDisplayed()
        compose.onNodeWithText("保存选项").assertIsDisplayed().performClick()
        compose.onNodeWithText("阅读选项第 29 项").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("保存选项").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, confirmed); visible = false }
        compose.waitForIdle()
        compose.runOnIdle { assertFalse(mounted); assertEquals(1, dismissed) }
        compose.onNodeWithText("阅读选项").assertDoesNotExist()
    }

    @Test fun legacySheetHandleDoesNotCoverContentOrAccumulatePadding() {
        compose.runOnUiThread {
            val controller = org.robolectric.Robolectric.buildActivity(ComponentActivity::class.java)
            controller.get().setTheme(R.style.KiyoriReaderTheme)
            controller.setup().visible()
            val dialog = BottomSheetDialog(controller.get(), R.style.KiyoriReaderBottomSheetDialog)
            val content = TextView(dialog.context).apply { text = "原生阅读内容" }
            dialog.setContentView(content)
            dialog.show()
            try {
                val behavior = dialog.behavior
                KiyoriReaderChrome.styleLegacySheet(dialog)
                val sheet = requireNotNull(dialog.findViewById<android.widget.FrameLayout>(com.google.android.material.R.id.design_bottom_sheet))
                val firstPadding = sheet.paddingTop
                KiyoriReaderChrome.styleLegacySheet(dialog)
                val handle = requireNotNull(sheet.findViewWithTag<android.view.View>("kiyori-sheet-handle"))
                assertEquals(firstPadding, sheet.paddingTop)
                assertEquals(2, sheet.childCount)
                assertSame(behavior, dialog.behavior)
                assertTrue(firstPadding >= handle.layoutParams.height)
                assertEquals(-handle.layoutParams.height.toFloat(), handle.translationY, .1f)
                sheet.measure(android.view.View.MeasureSpec.makeMeasureSpec(640, android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec(1000, android.view.View.MeasureSpec.EXACTLY))
                sheet.layout(0, 0, 640, 1000)
                assertTrue("拉柄覆盖正文", handle.bottom + handle.translationY <= content.top)
                assertEquals("原生阅读内容", content.text.toString())
            } finally { dialog.dismiss(); controller.pause().stop().destroy() }
        }
    }

    @Test fun legacySheetFollowsHostDarkOverrideAndRecolorsWithoutAccumulatingPadding() {
        compose.runOnUiThread {
            KiyoriReaderChrome.resetLegacySheetStateForTest()
            val controller = org.robolectric.Robolectric.buildActivity(ComponentActivity::class.java)
            controller.get().setTheme(R.style.KiyoriReaderTheme)
            controller.setup().visible()
            val dialog = BottomSheetDialog(controller.get(), R.style.KiyoriReaderBottomSheetDialog)
            val content = TextView(dialog.context).apply { text = "宿主题覆盖弹层" }
            dialog.setContentView(content)
            dialog.show()
            try {
                // 系统为浅色，但宿主强制深色：旧弹层必须使用宿主深色而不是系统浅色
                val darkMist = com.kiyori.design.theme.resolveKiyoriMistBackdropColors(isDark = true)
                val lightMist = com.kiyori.design.theme.resolveKiyoriMistBackdropColors(isDark = false)
                KiyoriReaderChrome.updateActiveLegacyPaletteForHost(isDark = true, mist = darkMist)
                val behavior = dialog.behavior

                KiyoriReaderChrome.styleLegacySheet(dialog)
                val sheet = requireNotNull(
                    dialog.findViewById<android.widget.FrameLayout>(com.google.android.material.R.id.design_bottom_sheet),
                )
                val initialPadding = sheet.paddingTop
                val firstBg = sheet.background as android.graphics.drawable.LayerDrawable
                val firstFillColor = (firstBg.getDrawable(0) as android.graphics.drawable.GradientDrawable).color?.defaultColor

                // 连续换为宿主浅色并再次调用 styleLegacySheet：必须重绘背景且不叠加 28dp 间距或重复拉柄
                KiyoriReaderChrome.updateActiveLegacyPaletteForHost(isDark = false, mist = lightMist)
                KiyoriReaderChrome.styleLegacySheet(dialog)
                val secondBg = sheet.background as android.graphics.drawable.LayerDrawable
                val secondFillColor = (secondBg.getDrawable(0) as android.graphics.drawable.GradientDrawable).color?.defaultColor

                assertEquals(initialPadding, sheet.paddingTop)
                assertEquals(2, sheet.childCount)
                assertSame(behavior, dialog.behavior)
                assertNotEquals("宿主深浅切换必须重新着色旧弹层背景", firstFillColor, secondFillColor)
            } finally {
                dialog.dismiss()
                controller.pause().stop().destroy()
                KiyoriReaderChrome.resetLegacySheetStateForTest()
            }
            assertEquals(0, KiyoriReaderChrome.activeLegacySheetSubscriberCountForTest())
        }
    }
}
