package com.kiyori.app.ai.shell

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.kiyori.feature.bilibili.BiliDownloadsPage
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiyoriDownloadPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun fullScreenDestinationKeepsTasksAndUsesPageBackWithoutSheetDismissal() {
        var pageBack = 0
        var openedTask = 0
        compose.setContent {
            MaterialTheme {
                BiliDownloadsPage(onBack = { pageBack++ }) {
                    Button(onClick = { openedTask++ }) { Text("打开下载任务") }
                }
            }
        }
        compose.onNodeWithText("哔哩哔哩 · 下载").assertIsDisplayed()
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.IsDialog)).assertCountEquals(0)
        compose.onNodeWithText("打开下载任务").performClick()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.runOnIdle {
            assertEquals(1, pageBack)
            assertEquals(1, openedTask)
        }
    }
}
