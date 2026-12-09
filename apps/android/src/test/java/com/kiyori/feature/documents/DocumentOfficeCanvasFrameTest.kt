package com.kiyori.feature.documents

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DocumentOfficeCanvasFrameTest {
    @get:Rule val compose = createComposeRule()

    @Test fun floatingControlsExposeTheDeskWhileContentKeepsItsSafeViewport() {
        val desk = mutableStateOf(Color(0xFFECEEF2))
        val inset = mutableStateOf(80.dp)
        compose.setContent {
            Box(Modifier.size(200.dp, 300.dp).background(Color.Magenta)) {
                DocumentOfficeCanvasFrame(desk.value, inset.value, Modifier.testTag("frame")) {
                    Box(Modifier.fillMaxSize().background(Color.Green).testTag("viewport"))
                }
            }
        }
        compose.onNodeWithTag("viewport").assertHeightIsEqualTo(220.dp)
        for (color in listOf(Color(0xFFECEEF2), Color(0xFF16181D), Color.White)) {
            compose.runOnIdle { desk.value = color }
            val pixels = compose.onNodeWithTag("frame").captureToImage().toPixelMap()
            // 底部与两侧空隙露出桌面，不能露出父宿主的整条 Magenta 背景。
            assertEquals(color, pixels[1, pixels.height - 2])
            assertEquals(color, pixels[pixels.width / 2, pixels.height - 2])
            assertEquals(Color.Green, pixels[pixels.width / 2, 2])
        }
        compose.runOnIdle { inset.value = 0.dp }
        compose.onNodeWithTag("viewport").assertHeightIsEqualTo(300.dp)
    }
}
