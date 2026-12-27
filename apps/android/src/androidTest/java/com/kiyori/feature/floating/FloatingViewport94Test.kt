package com.kiyori.feature.floating

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.kiyori.feature.floating.ui.window.screen.FloatingMessageViewport
import com.kiyori.feature.floating.ui.window.screen.FloatingWindowHistory
import com.kiyori.platform.services.core.ChatWindowLoadFailure
import com.kiyori.platform.services.core.ChatWindowLoadOperation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FloatingViewport94Test {
    @get:Rule val rule = createComposeRule()

    private fun row(id: Int, sender: String = "ai") = ChatMessage(sender = sender, timestamp = id.toLong())

    private val chatId = MutableStateFlow<String?>("A")
    private val messages = MutableStateFlow(listOf(row(10), row(12, "user")))
    private val older = MutableStateFlow(true)
    private val newer = MutableStateFlow(false)
    private val loading = MutableStateFlow(false)
    private val failure = MutableStateFlow<ChatWindowLoadFailure?>(null)
    private val input = mutableStateOf<InputProcessingState>(InputProcessingState.Idle)
    private val identities = mutableMapOf<String, Any>()
    private val indices = mutableMapOf<String, Int>()
    private var olderCalls = 0
    private var latestCalls = 0
    private var latestGate: CompletableDeferred<Unit>? = null
    private var cancelled = false
    private var retried: ChatWindowLoadFailure? = null
    private var dismissed: ChatWindowLoadFailure? = null
    private lateinit var more: String
    private lateinit var bottom: String
    private lateinit var changed: String
    private lateinit var close: String
    private lateinit var retry: String

    private fun showWindow() {
        val history = FloatingWindowHistory(
            chatId, messages, older, newer, loading, failure,
            loadOlder = {
                olderCalls++
                older.value = false
                newer.value = true
                true
            },
            loadNewer = { error("Unexpected newer page") },
            loadLatest = {
                latestCalls++
                loading.value = true
                try {
                    latestGate?.await()
                } finally {
                    cancelled = latestGate?.isActive == true
                }
                true
            },
            retry = { expected ->
                retried = expected
                failure.value = null
                failure.value = expected.copy()
            },
            dismiss = { expected ->
                dismissed = expected
                if (failure.value === expected) failure.value = null
            },
        )
        rule.setContent {
            MaterialTheme {
                more = stringResource(R.string.load_more_history)
                bottom = stringResource(R.string.history_scroll_to_bottom)
                changed = stringResource(R.string.chat_window_history_changed)
                close = stringResource(R.string.close)
                retry = stringResource(R.string.chat_window_retry)
                Box(Modifier.fillMaxWidth().height(300.dp)) {
                    FloatingMessageViewport(history, emptyList(), input.value) { id, index, message, _ ->
                        val label = "$id/${message.timestamp}"
                        val identity = remember { Any() }
                        SideEffect {
                            identities[label] = identity
                            indices[label] = index
                        }
                        Text(label, Modifier.fillMaxWidth().height(40.dp))
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun position() = rule.onNode(hasScrollAction()).fetchSemanticsNode()
        .config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun dragAway() {
        rule.onNode(hasScrollAction()).performTouchInput {
            swipe(Offset(centerX, height * .25f), Offset(centerX, height * .75f), durationMillis = 700)
        }
        assertTrue(position() > 0f)
        rule.onNodeWithContentDescription(bottom).assertIsDisplayed()
    }

    @Test
    fun reverse() {
        showWindow()
        val original = rule.runOnIdle { identities.getValue("A/12") }
        rule.runOnIdle {
            val republished = messages.value.map { it.copy() }
            messages.value = emptyList()
            messages.value = republished
        }
        rule.onNodeWithText(more).performClick()
        rule.runOnIdle {
            assertEquals(1, olderCalls)
            assertEquals(0, latestCalls)
            messages.value = listOf(row(10), row(11, "think"), row(12, "user"))
            input.value = InputProcessingState.Processing("")
        }
        rule.runOnIdle {
            assertSame(original, identities.getValue("A/12"))
            assertEquals(2, indices.getValue("A/12"))
            input.value = InputProcessingState.Completed
            messages.value = messages.value + row(13)
        }
        rule.onNodeWithText("A/12").assertIsDisplayed()
        rule.runOnIdle {
            assertSame(original, identities.getValue("A/12"))
            assertEquals(0, latestCalls)
            messages.value = (1..30).map { row(it) }
        }

        dragAway()
        rule.onNodeWithContentDescription(bottom).performClick()
        val invalidated = ChatWindowLoadFailure("A", ChatWindowLoadOperation.LATEST, historyChanged = true)
        rule.runOnIdle {
            assertEquals(1, latestCalls)
            assertTrue(loading.value)
            failure.value = invalidated
            loading.value = false
        }
        rule.onNodeWithText(changed).assertIsDisplayed()
        repeat(2) { rule.runOnIdle { messages.value = messages.value + row(31 + it) } }
        assertTrue(position() > 0f)
        rule.onNodeWithContentDescription(bottom).assertDoesNotExist()
        rule.runOnIdle { assertEquals(1, latestCalls) }

        rule.onNodeWithText(retry).performClick()
        val current = rule.runOnIdle {
            assertSame(invalidated, retried)
            requireNotNull(failure.value)
        }
        rule.onNodeWithText(close).performClick()
        rule.runOnIdle {
            assertTrue(current !== invalidated)
            assertEquals(invalidated, current)
            assertSame(current, dismissed)
            assertEquals(1, latestCalls)
        }

        rule.onNodeWithContentDescription(bottom).performClick()
        rule.runOnIdle {
            assertEquals(2, latestCalls)
            messages.value = messages.value + row(33)
        }
        rule.runOnIdle { newer.value = false }
        assertTrue(position() > 0f)
        rule.runOnIdle { loading.value = false }
        assertEquals(0f, position(), 0f)
        rule.onNodeWithText("A/33").assertIsDisplayed()

        dragAway()
        rule.runOnIdle { messages.value = messages.value + row(34) }
        assertTrue(position() > 0f)
        rule.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        rule.onNodeWithContentDescription(bottom).assertDoesNotExist()
        rule.runOnIdle { messages.value = messages.value + row(35) }
        assertEquals(0f, position(), 0f)
        rule.runOnIdle { assertEquals(2, latestCalls) }
    }

    @Test
    fun switchChat() {
        older.value = false
        messages.value = (1..30).map { row(it) }
        showWindow()
        dragAway()
        rule.runOnIdle { chatId.value = "B" }
        rule.onNodeWithText("B/30").assertIsDisplayed()
        rule.onNodeWithContentDescription(bottom).assertDoesNotExist()
        assertEquals(0f, position(), 0f)
        rule.runOnIdle {
            newer.value = true
            latestGate = CompletableDeferred()
        }
        rule.onNodeWithContentDescription(bottom).performClick()
        rule.runOnIdle {
            assertEquals(1, latestCalls)
            chatId.value = "A"
            newer.value = false
            loading.value = false
        }
        rule.runOnIdle {
            assertTrue(cancelled)
            latestGate?.complete(Unit)
        }
        rule.onNodeWithText("A/30").assertIsDisplayed()
        assertEquals(0f, position(), 0f)
        rule.runOnIdle { assertEquals(1, latestCalls) }
    }
}
