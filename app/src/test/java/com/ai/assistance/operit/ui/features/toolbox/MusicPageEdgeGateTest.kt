package com.ai.assistance.operit.ui.features.toolbox

import org.junit.Assert.*
import org.junit.Test

class MusicPageEdgeGateTest {
    @Test fun `only loaded ready bottom can request`() {
        val gate = MusicPageEdgeGate()
        assertFalse(gate.take(MusicPageEdge(0, true, true)))
        assertFalse(gate.take(MusicPageEdge(20, false, true)))
        assertFalse(gate.take(MusicPageEdge(20, true, false)))
        assertTrue(gate.take(MusicPageEdge(20, true, true)))
    }
    @Test fun `loading completion scroll and resume cannot repeat same page`() {
        val gate = MusicPageEdgeGate()
        assertTrue(gate.take(MusicPageEdge(20, true, true)))
        assertFalse(gate.take(MusicPageEdge(20, true, false)))
        assertFalse(gate.take(MusicPageEdge(20, false, true)))
        assertFalse(gate.take(MusicPageEdge(20, true, true)))
        assertTrue(gate.take(MusicPageEdge(40, true, true)))
    }
    @Test fun `new search owns a fresh boundary even with same result count`() {
        assertTrue(MusicPageEdgeGate().take(MusicPageEdge(20, true, true)))
        assertTrue(MusicPageEdgeGate().take(MusicPageEdge(20, true, true)))
    }
    @Test fun `refresh with same query resets consumed boundary`() {
        val gate = MusicPageEdgeGate()
        assertTrue(gate.take(MusicPageEdge(20, true, true)))
        assertFalse(gate.take(MusicPageEdge(0, false, false)))
        assertTrue(gate.take(MusicPageEdge(20, true, true)))
    }
}
