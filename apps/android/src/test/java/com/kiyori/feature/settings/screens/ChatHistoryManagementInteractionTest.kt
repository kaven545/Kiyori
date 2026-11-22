package com.kiyori.feature.settings.screens

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.CharacterGroupCard
import com.ai.assistance.operit.data.model.CharacterGroupChatStats
import com.kiyori.data.repository.UnboundWorkspaceDeletionResult
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class, qualifiers = "w400dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatHistoryManagementInteractionTest {
    @get:Rule val compose = createComposeRule()
    private fun label(id: Int, vararg args: Any): String =
        ApplicationProvider.getApplicationContext<Application>().getString(id, *args)

    @Test fun partialWorkspaceDeleteKeepsOnlyFailedSelectionAndRetriesIt() {
        val first = UnboundWorkspaceInfo("first", "/workspace/first", "内部存储")
        val second = UnboundWorkspaceInfo("second", "/workspace/second", "内部存储")
        val items = mutableStateOf(listOf(first, second))
        val calls = mutableListOf<Set<String>>()
        compose.setContent {
            MaterialTheme {
                UnboundWorkspaceCard(items.value) { targets ->
                    calls += targets
                    val failed = if (calls.size == 1) setOf(second.fullPath) else emptySet()
                    items.value = items.value.filter { it.fullPath in failed }
                    UnboundWorkspaceDeletionResult(targets - failed, failed)
                }
            }
        }
        compose.onNodeWithText(label(R.string.select_all_current_list)).performClick()
        compose.onNodeWithText(label(R.string.delete_selected_workspaces, 2)).performClick()
        compose.onNodeWithText(label(R.string.delete)).performClick()
        compose.onNodeWithText(label(R.string.delete_failed, "second")).assertExists()
        compose.onNodeWithText(label(R.string.delete)).performClick()
        compose.onNodeWithText(label(R.string.confirm_delete)).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(setOf(first.fullPath, second.fullPath), setOf(second.fullPath)), calls) }
    }

    @Test fun failedGroupReassignmentKeepsChosenTargetForExplicitRetry() {
        val visible = mutableStateOf(true)
        val calls = mutableListOf<Pair<String?, String>>()
        var completed: Pair<Int, String>? = null
        compose.setContent {
            MaterialTheme {
                if (visible.value) ChatHistoryGroupAssignDialog(
                    CharacterGroupChatStats("missing", 3, 5),
                    listOf(CharacterGroupCard("new", "目标群聊")),
                    onDismiss = { visible.value = false },
                    onReassign = { source, target ->
                        calls += source to target
                        if (calls.size == 1) error("test failure")
                        2
                    },
                    onAssigned = { count, name -> completed = count to name; visible.value = false },
                )
            }
        }
        compose.onNodeWithText("目标群聊").assertIsSelected()
        compose.onNodeWithText(label(R.string.assign_action)).performClick()
        compose.onNodeWithText(label(R.string.assign_failed_error, "test failure")).assertExists()
        compose.onNodeWithText("目标群聊").assertIsSelected()
        compose.onNodeWithText(label(R.string.assign_action)).performClick()
        compose.runOnIdle {
            assertEquals(listOf("missing" to "new", "missing" to "new"), calls)
            assertEquals(2 to "目标群聊", completed)
        }
    }
}
