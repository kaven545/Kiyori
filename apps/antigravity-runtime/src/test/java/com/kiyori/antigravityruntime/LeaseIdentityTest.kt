package com.kiyori.antigravityruntime

import com.kiyori.antigravityruntime.AntigravityCoordinator.LeaseKind
import com.kiyori.antigravityruntime.AntigravityCoordinator.TurnAdmission
import java.io.File
import java.io.IOException
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LeaseIdentityTest {
    @get:Rule val dir = TemporaryFolder()
    private val owner = AntigravityCoordinator
    private val file get() = File(dir.root, "identity.json")
    private val temporary get() = File(dir.root, "identity.json.tmp")

    private fun attempt(state: AntigravityIdentityState) = owner.acquireVerifiedTurn(
        AntigravityIdentityStore(file), "turn", state.registrationId, state.grantEpoch
    )

    private fun rejected(state: AntigravityIdentityState, code: String) {
        when (val admission = attempt(state)) {
            is TurnAdmission.Rejected -> assertEquals(code, admission.code)
            is TurnAdmission.Granted -> {
                owner.release(admission.lease)
                fail("unexpected turn admission")
            }
        }
    }

    @Test fun concurrentFirstReadAndMutationsShareOneSlotAcrossServices() {
        val count = 6
        val pool = Executors.newFixedThreadPool(count)
        val barrier = CyclicBarrier(count)
        fun runTogether(action: (AntigravityIdentityStore, Int) -> AntigravityIdentityState) =
            List(count) { index ->
                pool.submit<AntigravityIdentityState> {
                    val path = if (index % 2 == 0) file else File(dir.root, "./identity.json")
                    val service = AntigravityIdentityStore(path)
                    barrier.await(10, TimeUnit.SECONDS)
                    action(service, index)
                }
            }.map { it.get(20, TimeUnit.SECONDS) }
        try {
            val first = runTogether { store, _ -> store.read() }
            assertEquals(1, first.distinct().size)
            assertEquals(0L, first.first().grantEpoch)
            val changes = runTogether { store, index ->
                store.recordVerifiedSignIn(freshLogin = true, nowMillis = index + 1L)
            }
            assertEquals((1L..count.toLong()).toList(), changes.map { it.grantEpoch }.sorted())
            assertTrue(changes.all { it.installationId == first.first().installationId })
            assertEquals(count, changes.map { it.registrationId }.distinct().size)
            assertTrue(AntigravityIdentityStore(file).read() == changes.maxBy { it.grantEpoch })
            assertFalse(temporary.exists())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun invalidOrUnavailableExistingIdentityNeverBecomesAFreshIdentity() {
        val before = AntigravityIdentityStore(file).recordVerifiedSignIn(true, 1L)
        val valid = file.readText()
        val invalid = listOf(
            "", "{", "[]", "{}", "$valid trailing",
            JSONObject(valid).put("registrationId", "").toString(),
            JSONObject(valid).put("installationId", JSONObject.NULL).toString(),
            JSONObject(valid).put("grantEpoch", 0).toString(),
            JSONObject(valid).put("grantEpoch", "1").toString(),
            JSONObject(valid).put("grantEpoch", 1.5).toString(),
            JSONObject(valid).put("signedInVerified", "true").toString(),
            JSONObject(valid).apply { remove("lastVerifiedAtMillis") }.toString(),
        )
        for (raw in invalid) {
            file.writeText(raw)
            assertThrows(IllegalStateException::class.java) { AntigravityIdentityStore(file).read() }
            rejected(before, "IDENTITY_UNAVAILABLE")
            assertNull(owner.currentLease())
            assertTrue(file.readText() == raw)
            assertFalse(temporary.exists())
        }
        assertTrue(file.delete())
        assertThrows(IllegalStateException::class.java) { AntigravityIdentityStore(file).read() }
        assertFalse(file.exists())
        assertTrue(file.mkdir())
        rejected(before, "IDENTITY_UNAVAILABLE")
        assertTrue(file.isDirectory)
    }

    @Test fun sessionIdentityFailureExposesOnlyTheStableCode() {
        val failure = assertThrows(SessionIdentityUnavailable::class.java) {
            requireSessionIdentity { throw IOException("fixture path") }
        }
        assertEquals("IDENTITY_UNAVAILABLE", failure.message)
        assertNull(failure.cause)
        val cancelled = java.util.concurrent.CancellationException()
        assertSame(cancelled, assertThrows(java.util.concurrent.CancellationException::class.java) {
            requireSessionIdentity { throw cancelled }
        })
    }

    @Test fun interruptedWritePreventsInitialization() {
        temporary.writeText("incomplete")
        assertThrows(IllegalStateException::class.java) { AntigravityIdentityStore(file).read() }
        assertFalse(file.exists())
        assertEquals("incomplete", temporary.readText())
    }

    @Test fun failedReplacementPreservesTheOriginalButCannotAuthorizeOldTurns() {
        val service = AntigravityIdentityStore(file)
        val old = service.recordVerifiedSignIn(true, 1L)
        val original = file.readBytes()
        val failing = AntigravityIdentityStore(file) { staged, target ->
            assertEquals(temporary.canonicalFile, staged)
            assertEquals(file.canonicalFile, target)
            assertTrue(staged.length() > 0L)
            throw IOException("simulated replacement failure")
        }
        assertThrows(IOException::class.java) { failing.recordSignedOut(2L) }
        assertTrue(file.readBytes().contentEquals(original))
        assertTrue(temporary.isFile)
        rejected(old, "IDENTITY_UNAVAILABLE")
        // 模拟外部已经处理完临时记录。进程内仍须等待明确的授权变更。
        assertTrue(temporary.delete())
        rejected(old, "IDENTITY_UNAVAILABLE")
        assertThrows(IllegalStateException::class.java) { service.recordVerifiedSignIn(false, 3L) }
        val next = service.recordVerifiedSignIn(true, 4L)
        assertEquals(old.grantEpoch + 1, next.grantEpoch)
        rejected(old, "IDENTITY_EPOCH_MISMATCH")
    }

    @Test fun verificationOccursInsideTheLeaseAndQuotaSurvivesRejectedOrClosedTurns() {
        val account = AntigravityIdentityStore(file)
        val old = account.recordVerifiedSignIn(true, 1L)
        val mutation = requireNotNull(owner.tryAcquire("login", LeaseKind.ACCOUNT_OPERATION))
        try {
            account.recordSignedOut(2L)
            rejected(old, "RUNTIME_BUSY")
            assertSame(mutation, owner.currentLease())
        } finally {
            owner.release(mutation)
        }
        rejected(old, "AUTH_REQUIRED")
        assertNull(owner.currentLease())
        val next = account.recordVerifiedSignIn(true, 3L)
        val quota = requireNotNull(owner.tryAcquire("usage", LeaseKind.QUOTA_READ))
        try {
            rejected(old, "IDENTITY_EPOCH_MISMATCH")
            rejected(next.copy(grantEpoch = old.grantEpoch), "IDENTITY_EPOCH_MISMATCH")
            rejected(next.copy(registrationId = old.registrationId), "IDENTITY_EPOCH_MISMATCH")
            assertSame(quota, owner.currentLease())
            val granted = attempt(next) as TurnAdmission.Granted
            try {
                assertTrue(granted.identity == next)
                assertFalse(owner.release(granted.lease.copy()))
                assertSame(granted.lease, owner.currentLease())
                assertNull(owner.tryAcquire("logout", LeaseKind.ACCOUNT_OPERATION))
                assertNull(owner.tryAcquire("catalog", LeaseKind.CATALOG_PROBE))
                assertNull(owner.tryAcquire("usage2", LeaseKind.QUOTA_READ))
            } finally {
                assertTrue(owner.release(granted.lease))
            }
            assertSame(quota, owner.currentLease())
        } finally {
            assertTrue(owner.release(quota))
        }
        assertNull(owner.currentLease())
    }
}
