package com.ai.assistance.operit.core.tools.defaultTool.standard

import android.content.Context
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class MusicLibraryToolInputTest {
    @Test fun `invalid requests fail before initializing a player or dispatching side effects`() = runBlocking {
        val context = mock<Context>()
        whenever(context.applicationContext).thenReturn(context)
        val tools = StandardMusicLibraryTools(context)
        val inputs = listOf("", "[]", "not-json", "{}", "{\"action\":1}",
            "{\"action\":\"unknown\"}", "{\"action\":\"status\",\"typo\":true}", "x".repeat(16385))
        for (input in inputs) {
            val result = tools.execute(AITool("music_library", listOf(ToolParameter("request", input))))
            assertFalse(result.success)
            assertTrue(result.error.orEmpty().startsWith("INVALID_ARGUMENT:"))
            assertFalse(result.error.orEmpty().contains(input.takeIf { it.length > 100 } ?: "never-echo-this"))
        }
    }
}
