package com.kiyori.runtime.engines.codex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * W01-W02: Exhaustive & property verification of the 48-call HostCallBudget F/Q/E ledger.
 * Invariant: used + reserved + ordinaryRemaining == limit at every transition.
 */
class HostCallBudgetTest {

    private fun assertInvariant(snap: HostBudgetSnapshot) {
        assertEquals(
            "Budget invariant violated: $snap",
            snap.limit,
            snap.used + snap.reserved + snap.ordinaryRemaining,
        )
        assertTrue("used >= 0", snap.used >= 0)
        assertTrue("reserved >= 0", snap.reserved >= 0)
        assertTrue("ordinaryRemaining >= 0", snap.ordinaryRemaining >= 0)
    }

    @Test
    fun `staged write lifecycle reserves F Q E slots and preserves exact invariant`() {
        val budget = HostCallBudget(limit = 48)
        assertInvariant(budget.snapshot())

        // 1. Begin -> consumes 1 call and reserves F + Q + E (3 slots)
        val beginRes = budget.admit("c1", "kiyori_fs_write_begin")
        assertTrue(beginRes is BudgetAdmission.Admitted)
        budget.onBeginSucceeded("c1", "draft-1")
        val afterBegin = budget.snapshot()
        assertInvariant(afterBegin)
        assertEquals(1, afterBegin.used)
        assertEquals(3, afterBegin.reserved)
        assertEquals(44, afterBegin.ordinaryRemaining)

        // 2. First chunk consumes F slot; subsequent chunks consume ordinary slots
        val chunk1 = budget.admit("c2", "kiyori_fs_write_chunk", writeId = "draft-1") as BudgetAdmission.Admitted
        assertEquals(ConsumedSlot.DRAFT_FIRST_CHUNK_F, chunk1.consumedSlot)
        assertEquals(2, chunk1.snapshot.used)
        assertEquals(2, chunk1.snapshot.reserved)
        assertEquals(44, chunk1.snapshot.ordinaryRemaining)

        val chunk2 = budget.admit("c3", "kiyori_fs_write_chunk", writeId = "draft-1") as BudgetAdmission.Admitted
        assertEquals(ConsumedSlot.ORDINARY, chunk2.consumedSlot)
        assertEquals(3, chunk2.snapshot.used)
        assertEquals(2, chunk2.snapshot.reserved)
        assertEquals(43, chunk2.snapshot.ordinaryRemaining)

        // 3. Drain all 43 ordinary calls
        for (i in 1..43) {
            assertTrue(budget.admit("read_$i", "kiyori_fs_read") is BudgetAdmission.Admitted)
            assertInvariant(budget.snapshot())
        }
        val beforeCommit = budget.snapshot()
        assertEquals(46, beforeCommit.used)
        assertEquals(2, beforeCommit.reserved) // Q + E
        assertEquals(0, beforeCommit.ordinaryRemaining)
        assertEquals(HostBudgetPhase.RESERVED_ONLY_0, beforeCommit.phase)

        // 4. Ordinary read must now be rejected, while reserved Q status & E commit MUST succeed!
        assertTrue(budget.admit("read_extra", "kiyori_fs_read") is BudgetAdmission.Rejected)
        val statusRes = budget.admit("c_status", "kiyori_fs_write_status", writeId = "draft-1") as BudgetAdmission.Admitted
        assertEquals(ConsumedSlot.DRAFT_STATUS_Q, statusRes.consumedSlot)
        assertInvariant(statusRes.snapshot)

        val commitRes = budget.admit("c_commit", "kiyori_fs_write_commit", writeId = "draft-1") as BudgetAdmission.Admitted
        assertEquals(ConsumedSlot.DRAFT_END_E, commitRes.consumedSlot)
        val afterCommit = budget.onDraftSettled("draft-1")
        assertInvariant(afterCommit)
        assertEquals(48, afterCommit.used)
        assertEquals(0, afterCommit.reserved)
        assertEquals(0, afterCommit.ordinaryRemaining)
        assertEquals(HostBudgetPhase.EXHAUSTED_0, afterCommit.phase)
    }

    @Test
    fun `failed begin releases F Q E reservations while keeping used incremented`() {
        val budget = HostCallBudget(limit = 10)
        assertTrue(budget.admit("b1", "kiyori_fs_write_begin") is BudgetAdmission.Admitted)
        assertEquals(3, budget.snapshot().reserved)
        val afterFail = budget.onBeginFailed("b1")
        assertInvariant(afterFail)
        assertEquals(1, afterFail.used)
        assertEquals(0, afterFail.reserved)
        assertEquals(9, afterFail.ordinaryRemaining)
    }

    @Test
    fun `begin is denied when fewer than 4 ordinary slots remain`() {
        val budget = HostCallBudget(limit = 6)
        assertTrue(budget.admit("r1", "kiyori_fs_read") is BudgetAdmission.Admitted)
        assertTrue(budget.admit("r2", "kiyori_fs_read") is BudgetAdmission.Admitted)
        assertTrue(budget.admit("r3", "kiyori_fs_read") is BudgetAdmission.Admitted)
        // Only 3 slots left -> cannot admit begin (needs 1 + F + Q + E = 4)
        val denied = budget.admit("b_late", "kiyori_fs_write_begin")
        assertTrue(denied is BudgetAdmission.Rejected)
        assertInvariant(budget.snapshot())
    }

    @Test
    fun `randomized sequence of operations always maintains exact budget invariant`() {
        val rng = java.util.Random(20261223L)
        repeat(50) { trial ->
            val budget = HostCallBudget(limit = 48)
            val activeDrafts = mutableListOf<String>()
            var callSeq = 1
            var draftSeq = 1
            repeat(80) {
                val cid = "t${trial}_c${callSeq++}"
                when (rng.nextInt(6)) {
                    0 -> {
                        val did = "d${draftSeq++}"
                        if (budget.admit(cid, "kiyori_fs_write_begin") is BudgetAdmission.Admitted) {
                            if (rng.nextBoolean()) {
                                budget.onBeginSucceeded(cid, did)
                                activeDrafts += did
                            } else {
                                budget.onBeginFailed(cid)
                            }
                        }
                    }
                    1 -> budget.admit(cid, "kiyori_fs_read")
                    2 -> {
                        val did = activeDrafts.firstOrNull()
                        if (did != null) budget.admit(cid, "kiyori_fs_write_chunk", writeId = did)
                    }
                    3 -> {
                        val did = activeDrafts.firstOrNull()
                        if (did != null) budget.admit(cid, "kiyori_fs_write_status", writeId = did)
                    }
                    4 -> {
                        val did = activeDrafts.firstOrNull()
                        if (did != null && budget.admit(cid, "kiyori_fs_write_commit", writeId = did) is BudgetAdmission.Admitted) {
                            budget.onDraftSettled(did)
                            activeDrafts.remove(did)
                        }
                    }
                    5 -> {
                        val did = activeDrafts.lastOrNull()
                        if (did != null && budget.admit(cid, "kiyori_fs_write_abort", writeId = did) is BudgetAdmission.Admitted) {
                            budget.onDraftSettled(did)
                            activeDrafts.remove(did)
                        }
                    }
                }
                assertInvariant(budget.snapshot())
            }
        }
    }
}
