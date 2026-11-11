package com.kiyori.app.ai.shell

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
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
class FileSizeFilterSheetTest {
    @get:Rule val compose = createComposeRule()

    @Test fun presetsDoNotWriteUntilConfirmedAndCancelDiscardsDraft() {
        var opened by mutableStateOf(true)
        val commits = mutableListOf<Long>()
        compose.setContent { MaterialTheme {
            if (opened) FileSizeFilterSheet("设置过滤图片大小", 30L * 1024, { opened = false }, { commits += it })
        } }
        compose.onNodeWithText("小于100KB").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(commits.isEmpty()) }
        compose.onNodeWithText("取消").performClick()
        compose.waitForIdle()
        compose.runOnIdle { assertFalse(opened); assertTrue(commits.isEmpty()); opened = true }
        compose.onNodeWithText("小于500KB").performScrollTo().performClick()
        compose.onNodeWithText("确定").performClick()
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(listOf(500L * 1024), commits) }
    }

    @Test fun customLimitRejectsZeroNegativeInvalidAndOverflowInput() {
        var committed: Long? = null
        compose.setContent { MaterialTheme { FileSizeFilterSheet("设置过滤文档大小", 30L * 1024, {}, { committed = it }) } }
        compose.onNodeWithText("自定义").performScrollTo().performClick()
        compose.onNodeWithText("确定").assertIsEnabled()
        compose.onNodeWithText("自定义大小（KB）").performTextReplacement("0")
        compose.onNodeWithText("确定").assertIsNotEnabled()
        compose.onNodeWithText("自定义大小（KB）").performTextReplacement("256")
        compose.onNodeWithText("确定").performClick()
        compose.runOnIdle { assertEquals(256L * 1024, committed) }
        listOf("0", "-1", "abc", Long.MAX_VALUE.toString(), "1.5").forEach { assertNull(customFileSizeFilterBytes(it)) }
        assertEquals(30L * 1024, customFileSizeFilterBytes("30"))
    }
}
