package com.ai.assistance.operit.util

import org.junit.Assert.*
import org.junit.Test

class ReferentialKeyTest {
    @Test fun `key never hashes or compares the contents of large snapshots`() {
        val snapshot = object {
            override fun hashCode(): Int = error("content hash must not run on Main")
            override fun equals(other: Any?): Boolean = error("content comparison must not run on Main")
        }
        assertEquals(ReferentialKey(snapshot), ReferentialKey(snapshot))
        assertEquals(System.identityHashCode(snapshot), ReferentialKey(snapshot).hashCode())
        assertNotEquals(ReferentialKey(snapshot), ReferentialKey(Any()))
        assertNotEquals(ReferentialKey(listOf(1, 2)), ReferentialKey(listOf(1, 2)))
    }
}
