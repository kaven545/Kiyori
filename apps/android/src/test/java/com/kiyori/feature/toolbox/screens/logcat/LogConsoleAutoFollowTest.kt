package com.kiyori.feature.toolbox.screens.logcat

import android.app.Application
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class, qualifiers = "w400dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LogConsoleAutoFollowTest {
    @get:Rule val compose = createComposeRule()
    private var records by mutableStateOf(snapshot(0))
    private var enabled by mutableStateOf(true)
    private lateinit var list: LazyListState

    private fun show() {
        compose.setContent {
            MaterialTheme {
                list = rememberLazyListState()
                LogConsoleAutoFollow(list, records, enabled)
                LazyColumn(Modifier.fillMaxWidth().height(240.dp).testTag("logs"), state = list) {
                    items(records) { Text(it.text, Modifier.fillMaxWidth().height(48.dp)) }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun initialAndAppendedRecordsFollowTheLatestMeasuredRow() {
        show()
        compose.runOnIdle { assertFalse(list.canScrollForward) }
        compose.runOnIdle { records = records + LogConsoleRecord("20", "I", "test", "record 20") }
        compose.waitForIdle()
        compose.runOnIdle { assertFalse(list.canScrollForward); assertEquals(21, list.layoutInfo.totalItemsCount) }
    }

    @Test fun rollingBufferWithUnchangedCountStillKeepsTheLatestRecordVisible() {
        show()
        compose.runOnIdle { records = snapshot(1) }
        compose.waitForIdle()
        compose.onNodeWithText("record 20").assertIsDisplayed()
        compose.runOnIdle { assertFalse(list.canScrollForward) }
    }

    @Test fun userReadingOlderRecordsIsNotMovedByARefresh() {
        show()
        compose.onNodeWithTag("logs").performScrollToIndex(0)
        compose.waitForIdle()
        compose.runOnIdle { records = snapshot(1) }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(0, list.firstVisibleItemIndex); assertTrue(list.canScrollForward) }
    }

    @Test fun disabledAutoFollowLeavesTheInitialViewportAlone() {
        enabled = false
        show()
        compose.runOnIdle { assertEquals(0, list.firstVisibleItemIndex) }
    }

    private fun snapshot(start: Int) = (start until start + 20).map {
        LogConsoleRecord(it.toString(), "I", "test", "record $it")
    }
}
