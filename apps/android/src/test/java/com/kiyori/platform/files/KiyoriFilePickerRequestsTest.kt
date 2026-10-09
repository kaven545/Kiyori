package com.kiyori.platform.files

import org.junit.Assert.*
import org.junit.Test

class KiyoriFilePickerRequestsTest {
    @Test fun `saved callback identities are not reused after recreation`() {
        val previous = KiyoriFilePickerRequests()
        val old = previous.allocate()
        val recreated = KiyoriFilePickerRequests()
        recreated.restore(previous.snapshot())
        assertNotEquals(old, recreated.allocate())
    }

    @Test fun `restoring older state cannot roll back live identity counter`() {
        val requests = KiyoriFilePickerRequests()
        repeat(4) { requests.allocate() }
        val next = requests.snapshot()
        requests.restore(KiyoriFilePickerRequests.FIRST)
        assertEquals(next, requests.allocate())
    }

    @Test fun `exhaustion and invalid state fail instead of recycling callbacks`() {
        val requests = KiyoriFilePickerRequests()
        requests.restore(KiyoriFilePickerRequests.LAST)
        assertEquals(KiyoriFilePickerRequests.LAST, requests.allocate())
        assertThrows(IllegalStateException::class.java) { requests.allocate() }
        assertThrows(IllegalArgumentException::class.java) { requests.restore(-1) }
    }
}
