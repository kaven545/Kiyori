package com.kiyori.ui.common.markdown

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import com.kiyori.platform.util.markdown.MarkdownNode
import com.kiyori.platform.util.markdown.MarkdownNodeStable
import com.kiyori.platform.util.markdown.MarkdownProcessorType
import com.kiyori.platform.util.stream.Stream
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RenderBatchCoordinatorTest {
    @Test
    fun obsoleteStreamCannotFlushIntoANewRevisionOrAStaticReplay() = runTest {
        val state = StreamMarkdownRendererState()
        val old = state.startStream()
        val previous = BatchNodeUpdater(
            state.nodes, state.renderNodes, state.conversionCache, state.nodeAnimationStates,
            state.xmlNodeStreams, "old", this, canPublish = { state.ownsStream(old) },
        )
        previous.requestUpdate()
        val current = state.startStream()
        val node = MarkdownNode(MarkdownProcessorType.PLAIN_TEXT, "abc")
        state.nodes.add(node)
        previous.finish()
        advanceUntilIdle()
        assertEquals(0, state.renderNodes.size)
        assertEquals(true, state.ownsStream(current))
        state.renderNodes.add(node.toStableNode())
        state.collectedContent.append("abc")
        state.streamParsingCompletedSuccessfully = true
        assertEquals(true, state.prepareStatic("abc"))
        assertEquals(false, state.ownsStream(current))
        assertEquals(false, state.prepareStatic("xyz"))
        assertEquals(0, state.nodes.size)
        assertEquals(0, state.renderNodes.size)
        assertEquals(false, state.prepareStatic("abc"))
    }

    @Test
    fun `request while batch is pending is included without another input`() = runTest {
        var flushCount = 0
        val coordinator =
            RenderBatchCoordinator(
                scope = this,
                intervalMs = 200,
                onFlush = { flushCount++ },
            )

        coordinator.requestUpdate()
        advanceTimeBy(100)
        coordinator.requestUpdate()
        advanceUntilIdle()

        assertEquals(1, flushCount)
    }

    @Test
    fun `request during flush is drained before coordinator becomes idle`() = runTest {
        var flushCount = 0
        lateinit var coordinator: RenderBatchCoordinator
        coordinator =
            RenderBatchCoordinator(
                scope = this,
                intervalMs = 200,
                onFlush = {
                    flushCount++
                    if (flushCount == 1) {
                        coordinator.requestUpdate()
                    }
                },
            )

        coordinator.requestUpdate()
        advanceUntilIdle()

        assertEquals(2, flushCount)
    }

    @Test
    fun `tool xml tail mutation is rendered without another input`() = runTest {
        val nodes = mutableStateListOf<MarkdownNode>()
        val renderNodes = mutableStateListOf<MarkdownNodeStable>()
        val updater =
            BatchNodeUpdater(
                nodes = nodes,
                renderNodes = renderNodes,
                conversionCache = mutableMapOf(),
                nodeAnimationStates = mutableStateMapOf(),
                xmlNodeStreams = mutableMapOf<Int, Stream<String>>(),
                rendererId = "tool-xml-test",
                scope = this,
            )
        val toolNode = MarkdownNode(type = MarkdownProcessorType.XML_BLOCK)
        nodes.add(toolNode)

        val prefix = "<tool name=\"shell\"><param name=\"command\">echo par"
        updater.appendBlockChunk(toolNode, prefix)
        advanceUntilIdle()
        assertEquals(prefix, renderNodes.single().content)

        val tail = "tial</param></tool>"
        updater.appendBlockChunk(toolNode, tail)
        advanceUntilIdle()

        assertEquals(prefix + tail, renderNodes.single().content)
    }

    @Test
    fun `equal length block node replacement is rendered`() = runTest {
        val nodes = mutableStateListOf(MarkdownNode(MarkdownProcessorType.PLAIN_TEXT, "x"))
        val renderNodes = mutableStateListOf<MarkdownNodeStable>()
        val updater =
            BatchNodeUpdater(
                nodes = nodes,
                renderNodes = renderNodes,
                conversionCache = mutableMapOf(),
                nodeAnimationStates = mutableStateMapOf(),
                xmlNodeStreams = mutableMapOf<Int, Stream<String>>(),
                rendererId = "equal-length-block-test",
                scope = this,
            )

        updater.requestUpdate()
        advanceUntilIdle()

        nodes[0] = MarkdownNode(MarkdownProcessorType.BLOCK_LATEX, "x")
        updater.requestStructuralUpdate(0)
        advanceUntilIdle()

        assertEquals(MarkdownProcessorType.BLOCK_LATEX, renderNodes.single().type)
    }

    @Test
    fun `equal length child node replacement is rendered`() = runTest {
        val parent = MarkdownNode(MarkdownProcessorType.PLAIN_TEXT, "x")
        parent.children.add(MarkdownNode(MarkdownProcessorType.PLAIN_TEXT, "x"))
        val nodes = mutableStateListOf(parent)
        val renderNodes = mutableStateListOf<MarkdownNodeStable>()
        val updater =
            BatchNodeUpdater(
                nodes = nodes,
                renderNodes = renderNodes,
                conversionCache = mutableMapOf(),
                nodeAnimationStates = mutableStateMapOf(),
                xmlNodeStreams = mutableMapOf<Int, Stream<String>>(),
                rendererId = "equal-length-child-test",
                scope = this,
            )

        updater.requestUpdate()
        advanceUntilIdle()

        parent.children[0] = MarkdownNode(MarkdownProcessorType.INLINE_LATEX, "x")
        updater.requestStructuralUpdate(0)
        advanceUntilIdle()

        assertEquals(MarkdownProcessorType.INLINE_LATEX, renderNodes.single().children.single().type)
    }

    @Test
    fun longStreamOnlyRefreshesTheDirtyRangeAndFinalFlushCancelsStaleWork() = runTest {
        val nodes = mutableStateListOf<MarkdownNode>()
        val displayed = mutableStateListOf<MarkdownNodeStable>()
        val cache = mutableMapOf<Long, Pair<Int, MarkdownNodeStable>>()
        val updater = BatchNodeUpdater(
            nodes, displayed, cache, mutableMapOf(), mutableMapOf(), "long-history", this,
        )
        repeat(606) {
            nodes += MarkdownNode(MarkdownProcessorType.XML_BLOCK, "x".repeat(1_250))
            updater.requestUpdate()
        }
        advanceUntilIdle()
        val first = displayed.first()
        val before = displayed.toList()
        updater.appendBlockChunk(nodes.last(), "done")
        updater.finish()
        assertEquals("x".repeat(1_250) + "done", displayed.last().content)
        assertEquals(1_250, before.last().content.length)
        org.junit.Assert.assertSame(first, displayed.first())
        assertEquals(606, cache.size)
        nodes.clear()
        advanceUntilIdle()
        // An old scheduled callback must not wipe a newly installed document after finish().
        assertEquals(606, displayed.size)
        updater.requestUpdate()
        updater.finish()
        assertEquals(0, displayed.size)
        assertEquals(0, cache.size)
    }

    @Test
    fun staticReloadKeepsExistingNodesVisibleUntilAtomicCommitAndBumpsVersion() {
        val state = StreamMarkdownRendererState()
        val generation = state.startStream()
        val initialNode = MarkdownNode(MarkdownProcessorType.PLAIN_TEXT, "streamed text")
        state.nodes.add(initialNode)
        state.renderNodes.add(initialNode.toStableNode())
        state.collectedContent.append("streamed text")
        state.streamParsingCompletedSuccessfully = true

        // Exact match after completed stream is synchronized without re-parsing.
        assertEquals(true, state.isStaticSynchronized("streamed text"))
        assertEquals(false, state.isStaticSynchronized("updated text"))

        // Detaching for static reload cancels stream ownership without blanking renderNodes.
        val versionBefore = state.renderVersion
        state.detachForStaticReload()
        assertEquals(false, state.ownsStream(generation))
        assertEquals(1, state.renderNodes.size)
        assertEquals("streamed text", state.renderNodes.single().content)

        // Atomic commit replaces nodes and bumps renderVersion for O(1) memoization keys.
        val updated = listOf(MarkdownNode(MarkdownProcessorType.PLAIN_TEXT, "updated text").toStableNode())
        state.commitStaticNodes("updated text", updated)
        assertEquals(1, state.renderNodes.size)
        assertEquals("updated text", state.renderNodes.single().content)
        assertEquals(true, state.renderVersion > versionBefore)
        assertEquals(true, state.isStaticSynchronized("updated text"))
    }
}
