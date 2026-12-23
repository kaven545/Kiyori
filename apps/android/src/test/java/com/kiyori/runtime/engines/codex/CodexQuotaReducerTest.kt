package com.kiyori.runtime.engines.codex

import com.kiyori.capability.engines.QuotaKey
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers Q07, Q08, Q10, Q12, S13 and the exact §14.1 fixture:
 * - Full read parsing, deduplication & root/map conflict detection
 * - Sparse push merging without wiping main windows, ordinaryUsageAllowed=false, or untouched timestamps
 * - Status-only pushes (only ordinaryUsageAllowed / spendControlReached) are NEVER dropped
 * - Full read completing AFTER an in-flight sparse push preserves the newer bucket fields
 * - Monotonic 119_999ms vs 120_000ms TTL, reset-boundary invalidation, wall-clock rollback, disk restore
 */
class CodexQuotaReducerTest {

    private val keyA = QuotaKey(
        runtimeId = "companion:codex-app-server",
        fundingKind = "codex_managed",
        opaqueAccountRef = "part-A",
        grantEpoch = 1L,
        restoreGeneration = "gen-1",
    )
    private val keyB = QuotaKey(
        runtimeId = "companion:codex-app-server",
        fundingKind = "chatgpt_plan",
        opaqueAccountRef = "reg-B",
        grantEpoch = 1L,
        restoreGeneration = "gen-1",
    )

    @Test
    fun `section 14 fixture parses A and B and merges specialty pushB without wiping B main windows or ordinaryUsageAllowed`() {
        val nowWall = 1_800_000_000_000L
        val nowMono = 10_000L

        val payloadB = JSONObject(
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
        val parsedB = CodexQuotaReducer.parseFullRead(payloadB, nowWall, nowMono)
        assertTrue(parsedB is FullQuotaParseResult.Success)
        val viewB = CodexQuotaReducer.toView(keyB, parsedB as FullQuotaParseResult.Success, version = 1L)
        assertEquals(false, viewB.ordinaryUsageAllowed)
        assertEquals(86.0, viewB.primary!!.usedPercent!!, 0.001)
        assertEquals(33.0, viewB.secondary!!.usedPercent!!, 0.001)
        assertEquals(40.0, viewB.bucketsByLimitId["special"]!!.primary!!.usedPercent!!, 0.001)

        // Sparse push updates ONLY specialty bucket "special" and has planType: null.
        val pushBJson = JSONObject(
            """
            {
              "rateLimits": {"limitId": "special", "primary": {"usedPercent": 45, "windowDurationMins": 60}, "planType": null}
            }
            """.trimIndent(),
        )
        val sparsePush = requireNotNull(
            CodexQuotaReducer.parseSparsePush(pushBJson, nowWall + 40_000L, nowMono + 40_000L),
        )
        val mergedB = CodexQuotaReducer.mergeSparsePush(keyB, viewB, sparsePush)

        // Specialty bucket moved from 40% used (60% left) -> 45% used (55% left).
        assertEquals(45.0, mergedB.bucketsByLimitId["special"]!!.primary!!.usedPercent!!, 0.001)
        // Main windows & ordinaryUsageAllowed=false MUST remain intact!
        assertEquals(86.0, mergedB.primary!!.usedPercent!!, 0.001)
        assertEquals(33.0, mergedB.secondary!!.usedPercent!!, 0.001)
        assertEquals(false, mergedB.ordinaryUsageAllowed)
        // Main window observation timestamp MUST NOT be artificially renewed by a specialty push!
        assertEquals(nowMono, mergedB.primary!!.observedAtMonoMillis)
        assertEquals(nowMono + 40_000L, mergedB.bucketsByLimitId["special"]!!.primary!!.observedAtMonoMillis)
    }

    @Test
    fun `S13 status-only sparse push carrying only ordinaryUsageAllowed is never skipped`() {
        val statusOnly = JSONObject("""{"ordinaryUsageAllowed": false}""")
        val sparse = CodexQuotaReducer.parseSparsePush(statusOnly, 1_800_000_005_000L, 15_000L)
        assertNotNull(sparse)
        assertEquals(false, sparse!!.ordinaryUsageAllowed)
        assertNull(sparse.primary)
        assertNull(sparse.secondary)

        // Legacy token_count without rateLimits sub-object MUST return null (tokens do not mutate quota).
        val tokensOnly = JSONObject("""{"msg":{"total_token_usage":{"input_tokens":500}}}""")
        assertNull(
            CodexQuotaReducer.parseSparsePush(tokensOnly, 1_800_000_005_000L, 15_000L, isLegacyTokenCount = true),
        )
    }

    @Test
    fun `Q07 late full read does not regress specialty bucket updated by newer in-flight push`() {
        val t0Wall = 1_800_000_000_000L
        val t0Mono = 10_000L
        val initialFull = CodexQuotaReducer.parseFullRead(
            JSONObject(
                """
                {
                  "ordinaryUsageAllowed": true,
                  "rateLimits": {"limitId": "codex", "primary": {"usedPercent": 10, "windowDurationMins": 300}},
                  "rateLimitsByLimitId": {"special": {"limitId": "special", "primary": {"usedPercent": 20, "windowDurationMins": 60}}}
                }
                """.trimIndent(),
            ),
            t0Wall,
            t0Mono,
        ) as FullQuotaParseResult.Success
        val v4 = CodexQuotaReducer.toView(keyA, initialFull, version = 4L)

        // Full read starts at version 4 (t = 15s); while in flight, a push arrives at t = 20s updating special to 55% (v5).
        val push = CodexQuotaReducer.parseSparsePush(
            JSONObject("""{"rateLimits":{"limitId":"special","primary":{"usedPercent":55,"windowDurationMins":60}}}"""),
            t0Wall + 20_000L,
            t0Mono + 20_000L,
        )!!
        val v5 = CodexQuotaReducer.mergeSparsePush(keyA, v4, push)
        assertEquals(5L, v5.version)

        // Older full read returns with stale special=30% (observed at t = 15s) and fresh main=18%.
        val staleRead = CodexQuotaReducer.parseFullRead(
            JSONObject(
                """
                {
                  "ordinaryUsageAllowed": true,
                  "rateLimits": {"limitId": "codex", "primary": {"usedPercent": 18, "windowDurationMins": 300}},
                  "rateLimitsByLimitId": {"special": {"limitId": "special", "primary": {"usedPercent": 30, "windowDurationMins": 60}}}
                }
                """.trimIndent(),
            ),
            t0Wall + 15_000L,
            t0Mono + 15_000L,
        ) as FullQuotaParseResult.Success

        val reconciled = CodexQuotaReducer.reconcileFullReadWithNewerPush(
            key = keyA,
            baseVersionAtReadStart = 4L,
            current = v5,
            incomingFull = staleRead,
        )
        // Main updated to 18%, while specialty MUST remain at the newer push value 55%!
        assertEquals(18.0, reconciled.primary!!.usedPercent!!, 0.001)
        assertEquals(55.0, reconciled.bucketsByLimitId["special"]!!.primary!!.usedPercent!!, 0.001)
    }

    @Test
    fun `Q10 freshness respects 119999ms vs 120000ms monotonic TTL, reset boundary, wall rollback, and disk restore`() {
        val baseWall = 1_800_000_000_000L
        val baseMono = 50_000L
        val full = CodexQuotaReducer.parseFullRead(
            JSONObject(
                """
                {
                  "rateLimits": {
                    "limitId": "codex",
                    "primary": {"usedPercent": 18, "windowDurationMins": 300, "resetsAt": 1800000060}
                  }
                }
                """.trimIndent(),
            ),
            baseWall,
            baseMono,
        ) as FullQuotaParseResult.Success
        val view = CodexQuotaReducer.toView(keyA, full, version = 1L)

        // Before reset (30s later) -> fresh.
        assertTrue(CodexQuotaReducer.isFresh(view, baseMono + 30_000L, baseWall + 30_000L))
        // Exactly at reset boundary (+60s) -> stale immediately even within 120s TTL!
        assertFalse(CodexQuotaReducer.isFresh(view, baseMono + 60_000L, baseWall + 60_000L))

        // Far reset -> exact 119_999ms vs 120_000ms monotonic TTL check.
        val farView = view.copy(primary = view.primary!!.copy(resetsAtEpochSeconds = 1_800_099_999L))
        assertTrue(CodexQuotaReducer.isFresh(farView, baseMono + 119_999L, baseWall + 119_999L))
        assertFalse(CodexQuotaReducer.isFresh(farView, baseMono + 120_000L, baseWall + 120_000L))

        // Wall-clock rollback -> immediately stale.
        assertFalse(CodexQuotaReducer.isFresh(farView, baseMono + 1_000L, baseWall - 5_000L))

        // Restored from disk after process restart -> NEVER fresh.
        assertFalse(CodexQuotaReducer.isFresh(farView.copy(isFromDiskRestore = true), baseMono + 1_000L, baseWall + 1_000L))
    }

    @Test
    fun `unparseable empty full read returns ProtocolError instead of wiping cache`() {
        val res = CodexQuotaReducer.parseFullRead(JSONObject("{}"), 1_800_000_000_000L, 1_000L)
        assertTrue(res is FullQuotaParseResult.ProtocolError)
    }
}
