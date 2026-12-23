package com.kiyori.data.engines

import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.engines.CodexSource
import com.kiyori.capability.engines.FundingRef
import com.kiyori.capability.engines.QuotaKey
import com.kiyori.platform.accounts.secure.RegistrationCipher
import com.kiyori.platform.engines.EncryptedQuotaStore
import com.kiyori.runtime.engines.codex.CodexQuotaReducer
import com.kiyori.runtime.engines.codex.FullQuotaParseResult
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers S01, S02, Q01–Q06, Q11, Q13 and the §14.1 A/B/pushB multi-account isolation matrix:
 * - Zero cross-account leakage between A (82%/39%) and B (14%/67%) within 2 minutes.
 * - Forced refresh on B queries ONLY B; unsupported B never borrows A.
 * - Concurrent refreshes on the same QuotaKey coalesce into a single RPC.
 * - Revocation tombstones drop late in-flight responses and delete disk slots without resurrection.
 * - Legacy unowned `codex_rate_limits.enc` is purged on startup and never attributed to any account.
 */
class CodexQuotaRepositoryTest {

    private class PassthroughTestCipher : RegistrationCipher {
        override fun encrypt(aad: ByteArray, plaintext: ByteArray): ByteArray {
            // Prefix with aad length + aad so wrong-AAD decryption deterministically fails!
            val out = java.io.ByteArrayOutputStream()
            out.write((aad.size ushr 8) and 0xFF)
            out.write(aad.size and 0xFF)
            out.write(aad)
            out.write(plaintext)
            return out.toByteArray()
        }

        override fun decrypt(aad: ByteArray, ciphertext: ByteArray): ByteArray {
            require(ciphertext.size >= 2)
            val len = ((ciphertext[0].toInt() and 0xFF) shl 8) or (ciphertext[1].toInt() and 0xFF)
            require(ciphertext.size >= 2 + len)
            val storedAad = ciphertext.copyOfRange(2, 2 + len)
            require(storedAad.contentEquals(aad)) { "AAD_MISMATCH" }
            return ciphertext.copyOfRange(2 + len, ciphertext.size)
        }
    }

    private val sourceA = CodexSource.resolve(FundingRef.CodexManaged("part-A", 1L, "Personal"))
    private val sourceB = CodexSource.resolve(FundingRef.ChatGptPlan(ConnectionId("reg-B"), 1L, "Team B"))
    private val keyA = sourceA.toQuotaKey("gen-1")
    private val keyB = sourceB.toQuotaKey("gen-1")

    private val jsonA = JSONObject(
        """
        {
          "ordinaryUsageAllowed": true,
          "rateLimits": {
            "limitId": "codex",
            "primary": {"usedPercent": 18, "windowDurationMins": 300, "resetsAt": 1800003600},
            "secondary": {"usedPercent": 61, "windowDurationMins": 10080, "resetsAt": 1800259200}
          }
        }
        """.trimIndent(),
    )
    private val jsonB = JSONObject(
        """
        {
          "ordinaryUsageAllowed": false,
          "rateLimits": {
            "limitId": "codex",
            "primary": {"usedPercent": 86, "windowDurationMins": 300, "resetsAt": 1800007200},
            "secondary": {"usedPercent": 33, "windowDurationMins": 10080, "resetsAt": 1800345600}
          },
          "rateLimitsByLimitId": {
            "special": {"limitId": "special", "primary": {"usedPercent": 40, "windowDurationMins": 60}}
          }
        }
        """.trimIndent(),
    )

    @Test
    fun `Q01 S01 S02 switching A to B to A within 2 minutes isolates caches, forced refresh, and specialty push`() = runTest {
        val tempRoot = Files.createTempDirectory("kiyori_quota_q01").toFile()
        try {
            val legacyDir = File(tempRoot, "v1").apply { mkdirs() }
            val legacyUnowned = File(legacyDir, "codex_rate_limits.enc").apply { writeText("old-global-A") }
            val store = EncryptedQuotaStore(File(tempRoot, "v2_quota"), legacyDir, "com.kiyori", PassthroughTestCipher())
            // Legacy unowned file MUST be purged immediately on init!
            assertFalse(legacyUnowned.exists())

            var wall = 1_800_000_000_000L
            var mono = 10_000L
            val readCountA = AtomicInteger(0)
            val readCountB = AtomicInteger(0)

            val repo = CodexQuotaRepository(
                store = store,
                isAuthorized = { _, _ -> true },
                readFromSource = { src, _ ->
                    when (src) {
                        sourceA -> {
                            readCountA.incrementAndGet()
                            QuotaReadResponse.Payload(jsonA)
                        }
                        sourceB -> {
                            readCountB.incrementAndGet()
                            QuotaReadResponse.Payload(jsonB)
                        }
                        else -> QuotaReadResponse.NotSupported()
                    }
                },
                wallClockMillis = { wall },
                monoClockMillis = { mono },
                scope = this,
            )

            // t = 0: Open chat A -> fetches A (82% / 39%).
            assertEquals(QuotaRefreshOutcome.UPDATED, repo.refresh(sourceA, keyA, QuotaRefreshReason.AUTO_ON_OPEN))
            val stateA0 = repo.currentState(keyA) as QuotaUiState.Available
            assertEquals(18.0, stateA0.data.primary!!.usedPercent!!, 0.001)
            assertEquals(61.0, stateA0.data.secondary!!.usedPercent!!, 0.001)
            assertEquals(1, readCountA.get())

            // t = 20s: Switch to chat B -> MUST NEVER see A's numbers; auto refresh reads B once (14% / 67%).
            wall += 20_000L; mono += 20_000L
            assertTrue(repo.currentState(keyB) is QuotaUiState.Loading)
            assertEquals(QuotaRefreshOutcome.UPDATED, repo.refresh(sourceB, keyB, QuotaRefreshReason.AUTO_ON_OPEN))
            val stateB0 = repo.currentState(keyB) as QuotaUiState.Available
            assertEquals(keyB, stateB0.key)
            assertEquals(86.0, stateB0.data.primary!!.usedPercent!!, 0.001)
            assertEquals(false, stateB0.data.ordinaryUsageAllowed)
            assertEquals(1, readCountB.get())

            // t = 25s: Manual forced refresh on B -> queries ONLY B (countB=2, countA stays 1!).
            wall += 5_000L; mono += 5_000L
            assertEquals(QuotaRefreshOutcome.UPDATED, repo.refresh(sourceB, keyB, QuotaRefreshReason.MANUAL_FORCE))
            assertEquals(1, readCountA.get())
            assertEquals(2, readCountB.get())

            // t = 40s: Live specialty push on B updates B.special to 45% used (55% left); A stays untouched!
            wall += 15_000L; mono += 15_000L
            val leaseB = QuotaSessionLease(keyB, "sess-B-1", hostEpoch = 11L)
            val pushB = CodexQuotaReducer.parseSparsePush(
                JSONObject("""{"rateLimits":{"limitId":"special","primary":{"usedPercent":45,"windowDurationMins":60},"planType":null}}"""),
                wall,
                mono,
            )!!
            assertTrue(repo.onPush(leaseB, sourceB, pushB))
            val stateB1 = repo.currentState(keyB) as QuotaUiState.Available
            assertEquals(45.0, stateB1.data.bucketsByLimitId["special"]!!.primary!!.usedPercent!!, 0.001)
            assertEquals(false, stateB1.data.ordinaryUsageAllowed)

            // Return to A within 2 minutes -> hits A's own fresh cache without extra read, still 18% / 61%!
            assertEquals(QuotaRefreshOutcome.CACHE_HIT, repo.refresh(sourceA, keyA, QuotaRefreshReason.AUTO_ON_OPEN))
            val stateA1 = repo.currentState(keyA) as QuotaUiState.Available
            assertEquals(18.0, stateA1.data.primary!!.usedPercent!!, 0.001)
            assertEquals(61.0, stateA1.data.secondary!!.usedPercent!!, 0.001)
            assertEquals(true, stateA1.data.ordinaryUsageAllowed)
            assertEquals(1, readCountA.get())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `Q04 unsupported plan source B shows NOT_SUPPORTED and never queries official login A`() = runTest {
        val readCountA = AtomicInteger(0)
        val repo = CodexQuotaRepository(
            store = null,
            isAuthorized = { _, _ -> true },
            readFromSource = { src, _ ->
                if (src == sourceA) {
                    readCountA.incrementAndGet()
                    QuotaReadResponse.Payload(jsonA)
                } else {
                    QuotaReadResponse.NotSupported()
                }
            },
            scope = this,
        )
        assertEquals(QuotaRefreshOutcome.UPDATED, repo.refresh(sourceA, keyA))
        assertEquals(QuotaRefreshOutcome.NOT_SUPPORTED, repo.refresh(sourceB, keyB))
        val stateB = repo.currentState(keyB) as QuotaUiState.Unavailable
        assertEquals(QuotaUnavailableReason.NOT_SUPPORTED, stateB.reason)
        // A was never queried as a fallback for B, and A's state remains intact.
        assertEquals(1, readCountA.get())
        assertTrue(repo.currentState(keyA) is QuotaUiState.Available)
    }

    @Test
    fun `Q03 concurrent refreshes for same key coalesce into one RPC`() = runTest {
        val gate = CompletableDeferred<QuotaReadResponse>()
        val calls = AtomicInteger(0)
        val repo = CodexQuotaRepository(
            store = null,
            isAuthorized = { _, _ -> true },
            readFromSource = { _, _ ->
                calls.incrementAndGet()
                gate.await()
            },
            scope = this,
        )
        val d1 = async { repo.refresh(sourceA, keyA, QuotaRefreshReason.MANUAL_FORCE) }
        val d2 = async { repo.refresh(sourceA, keyA, QuotaRefreshReason.MANUAL_FORCE) }
        // Advance until first call registers in-flight.
        testScheduler.runCurrent()
        gate.complete(QuotaReadResponse.Payload(jsonA))
        val r1 = d1.await()
        val r2 = d2.await()
        assertEquals(1, calls.get())
        assertTrue(setOf(r1, r2) == setOf(QuotaRefreshOutcome.UPDATED, QuotaRefreshOutcome.JOINED_IN_FLIGHT))
    }

    @Test
    fun `Q06 revoking A drops late in-flight response and prevents disk resurrection`() = runTest {
        val tempRoot = Files.createTempDirectory("kiyori_quota_q06").toFile()
        try {
            val store = EncryptedQuotaStore(File(tempRoot, "v2_quota"), File(tempRoot, "v1"), "com.kiyori", PassthroughTestCipher())
            val slowResponse = CompletableDeferred<QuotaReadResponse>()
            var authorizedA = true

            val repo = CodexQuotaRepository(
                store = store,
                isAuthorized = { src, _ -> if (src == sourceA) authorizedA else true },
                readFromSource = { _, _ -> slowResponse.await() },
                scope = this,
            )

            val inFlight = async { repo.refresh(sourceA, keyA, QuotaRefreshReason.MANUAL_FORCE) }
            testScheduler.runCurrent()

            // Revoke A BEFORE slow response arrives!
            authorizedA = false
            repo.revoke(QuotaRevokeScope.ByAccountRef("codex_managed", "part-A"))

            // Force late response to complete after revocation.
            slowResponse.complete(QuotaReadResponse.Payload(jsonA))
            assertEquals(QuotaRefreshOutcome.REJECTED_REVOKED_OR_UNAUTHORIZED, inFlight.await())

            // State MUST stay Unavailable(REVOKED) and disk slot MUST remain deleted!
            val finalState = repo.currentState(keyA) as QuotaUiState.Unavailable
            assertEquals(QuotaUnavailableReason.REVOKED, finalState.reason)
            assertNull(store.read(keyA))

            // Late push for revoked A MUST also be dropped.
            val leaseA = QuotaSessionLease(keyA, "sess-A-old", hostEpoch = 1L)
            val push = CodexQuotaReducer.parseSparsePush(jsonA, 1_800_000_000_000L, 10_000L)!!
            assertFalse(repo.onPush(leaseA, sourceA, push))
            assertNull(store.read(keyA))
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `Q11 wrong-slot ciphertext and different restoreGeneration are rejected cleanly`() {
        val tempRoot = Files.createTempDirectory("kiyori_quota_q11").toFile()
        try {
            val store = EncryptedQuotaStore(File(tempRoot, "v2_quota"), File(tempRoot, "v1"), "com.kiyori", PassthroughTestCipher())
            val parsed = CodexQuotaReducer.parseFullRead(jsonA, 1_800_000_000_000L, 10_000L) as FullQuotaParseResult.Success
            val viewA = CodexQuotaReducer.toView(keyA, parsed)
            assertTrue(store.write(viewA))

            // Same key reads back marked as isFromDiskRestore=true.
            val restored = store.read(keyA)
            assertNotNull(restored)
            assertTrue(restored!!.isFromDiskRestore)

            // Different restoreGeneration cannot read old slot!
            val keyNewGen = keyA.copy(restoreGeneration = "gen-2")
            assertNull(store.read(keyNewGen))

            // Copying ciphertext file from slot A into slot B MUST fail AAD / key verification!
            val fileA = File(File(tempRoot, "v2_quota"), "slot_${keyA.toOpaqueSlotId()}.enc")
            val fileB = File(File(tempRoot, "v2_quota"), "slot_${keyB.toOpaqueSlotId()}.enc")
            fileA.copyTo(fileB, overwrite = true)
            assertNull(store.read(keyB))
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
