package com.kiyori.runtime.tools.agent

import com.kiyori.platform.accessibility.AccessibilityObservation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.*

class PhoneAgentObservationTest {
    private val snapshot = AccessibilityObservation("s1", 1, "test.target", 1, "<hierarchy/>", "Save")

    @Test fun treeOnlyObservationDoesNotRequestOrMisreportAnImage() = runTest {
        val tools = mock<ToolImplementations>()
        whenever(tools.awaitUiStable()).thenReturn(true)
        whenever(tools.observeUi()).thenReturn(snapshot)
        whenever(tools.isUiObservationCurrent("s1")).thenReturn(true)
        val result = collectPhoneAgentObservation(tools, true, includeScreenshot = false) { error("unexpected screenshot") }
        assertNull(result.image)
        assertEquals(snapshot, result.nodes)
        assertEquals("", result.diagnostic)
    }

    @Test fun `continuous page updates do not suppress capture and nodes are read after the image`() = runTest {
        val order = mutableListOf<String>()
        val tools = mock<ToolImplementations>()
        whenever(tools.awaitUiStable()).thenAnswer { order += "settle"; false }
        whenever(tools.observeUi()).thenAnswer { order += "nodes"; snapshot }
        whenever(tools.isUiObservationCurrent("s1")).thenReturn(true)
        val result = collectPhoneAgentObservation(tools, true) { order += "image"; "image-link" to (100 to 200) }
        assertEquals(listOf("settle", "image", "nodes"), order)
        assertEquals("image-link", result.image)
        assertEquals(snapshot, result.nodes)
        assertTrue(result.diagnostic.contains("still changing"))
    }

    @Test fun `stale nodes are removed without discarding a real screenshot`() = runTest {
        val tools = mock<ToolImplementations>()
        whenever(tools.awaitUiStable()).thenReturn(true)
        whenever(tools.observeUi()).thenReturn(snapshot)
        whenever(tools.isUiObservationCurrent("s1")).thenReturn(false)
        val result = collectPhoneAgentObservation(tools, true) { "current-image" to null }
        assertEquals("current-image", result.image)
        assertNull(result.nodes)
        assertTrue(result.diagnostic.contains("stale node and coordinate input remain blocked"))
    }

    @Test fun `dynamic content updates within the same window retain nodes for node actions and finish verification`() = runTest {
        val tools = mock<ToolImplementations>()
        whenever(tools.awaitUiStable()).thenReturn(false)
        whenever(tools.observeUi()).thenReturn(snapshot)
        whenever(tools.isUiObservationCurrent("s1")).thenReturn(false)
        whenever(tools.isUiObservationWindowCurrent("s1")).thenReturn(true)
        val result = collectPhoneAgentObservation(tools, true) { "video-frame" to (1440 to 3104) }
        assertEquals("video-frame", result.image)
        assertEquals(snapshot, result.nodes)
        assertTrue(result.diagnostic.contains("Dynamic content is updating"))
    }

    @Test fun `screenshot rejection keeps useful nodes and exposes the actual failure`() = runTest {
        val tools = mock<ToolImplementations>()
        whenever(tools.awaitUiStable()).thenReturn(true)
        whenever(tools.observeUi()).thenReturn(snapshot)
        whenever(tools.isUiObservationCurrent("s1")).thenReturn(true)
        val result = collectPhoneAgentObservation(tools, true) { error("Android code=3") }
        assertNull(result.image)
        assertEquals(snapshot, result.nodes)
        assertTrue(result.diagnostic.contains("Android code=3"))
    }

    @Test fun `a selected virtual screen capture never queries the main hierarchy`() = runTest {
        val tools = mock<ToolImplementations>()
        val result = collectPhoneAgentObservation(tools, false) { null to null }
        assertNull(result.image)
        assertNull(result.nodes)
        verifyNoInteractions(tools)
    }

    @Test fun `capture cancellation propagates instead of turning into missing screen`() = runTest {
        val tools = mock<ToolImplementations>()
        try {
            collectPhoneAgentObservation(tools, false) { throw CancellationException("User stopped") }
            fail("Cancellation was swallowed")
        } catch (cancelled: CancellationException) { assertEquals("User stopped", cancelled.message) }
    }
}
