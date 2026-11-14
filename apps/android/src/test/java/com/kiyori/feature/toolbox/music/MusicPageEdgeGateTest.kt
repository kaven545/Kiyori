package com.kiyori.feature.toolbox.music

import org.junit.Assert.*
import org.junit.Test

class MusicPageEdgeGateTest {
    @Test fun `only loaded ready bottom can request`() {
        val gate = MusicPageEdgeGate()
        assertFalse(gate.take(MusicPageEdge(0, true, true)))
        assertFalse(gate.take(MusicPageEdge(20, false, true)))
        assertFalse(gate.take(MusicPageEdge(20, true, false)))
        assertFalse(gate.take(MusicPageEdge(20, true, true)))
        assertTrue(gate.take(MusicPageEdge(20, true, true, scrolling = true)))
    }
    @Test fun `loading completion scroll and resume cannot repeat same page`() {
        val gate = MusicPageEdgeGate()
        assertTrue(gate.take(MusicPageEdge(20, true, true, scrolling = true)))
        assertFalse(gate.take(MusicPageEdge(20, true, false)))
        assertFalse(gate.take(MusicPageEdge(20, false, true)))
        assertFalse(gate.take(MusicPageEdge(20, true, true)))
        assertTrue(gate.take(MusicPageEdge(40, true, true, scrolling = true)))
    }
    @Test fun `a completed short page cannot chain another request after scrolling stops`() {
        val gate = MusicPageEdgeGate()
        assertTrue(gate.take(MusicPageEdge(20, true, true, scrolling = true)))
        assertFalse(gate.take(MusicPageEdge(20, true, false)))
        assertFalse(gate.take(MusicPageEdge(40, true, true)))
        assertFalse(gate.take(MusicPageEdge(40, true, true)))
        assertTrue(gate.take(MusicPageEdge(40, true, true, scrolling = true)))
    }
    @Test fun `new search owns a fresh boundary even with same result count`() {
        assertTrue(MusicPageEdgeGate().take(MusicPageEdge(20, true, true, scrolling = true)))
        assertFalse(MusicPageEdgeGate().take(MusicPageEdge(20, true, true)))
    }
    @Test fun `refresh with same query resets consumed boundary`() {
        val gate = MusicPageEdgeGate()
        assertTrue(gate.take(MusicPageEdge(20, true, true, scrolling = true)))
        assertFalse(gate.take(MusicPageEdge(0, false, false)))
        assertFalse(gate.take(MusicPageEdge(20, true, true)))
        assertTrue(gate.take(MusicPageEdge(20, true, true, scrolling = true)))
    }
}
