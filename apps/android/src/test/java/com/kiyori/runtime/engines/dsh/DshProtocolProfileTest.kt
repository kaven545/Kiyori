package com.kiyori.runtime.engines.dsh

import com.kiyori.platform.engines.acp.AcpPeerProfile
import com.kiyori.platform.engines.acp.AcpSessionResumeStrategy
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B10-01 .. B10-07:
 * - DSH pairing rejects non-loopback hosts, invalid schemes, missing token, and redacts token in toString()
 * - DSH `getState` + `session/list` alone NEVER promotes to `SESSION_PROTOCOL_VERIFIED`
 * - DSH composite `(provider, model)` selection object decoded accurately
 * - DSH connection epoch guard rejects stale frames after re-pairing
 * - ACP peer lacking load/resume yields `UNSUPPORTED_MUST_BRANCH` (never silently calls `new`)
 * - Antigravity preview stays `productionVisible = false`
 */
class DshProtocolProfileTest {

    @Test
    fun `B10-01 validates strict loopback pairing URL and redacts raw token`() {
        val ok = DshProtocolProfile.validatePairingLink("http://127.0.0.1:41923/?token=secret_tok_987654").getOrThrow()
        assertEquals(41923, ok.port)
        assertFalse("toString must NEVER leak raw token", ok.toString().contains("secret_tok_987654"))

        val badLinks = listOf(
            "http://192.168.1.10:41923/?token=secret_tok_987654",
            "https://127.0.0.1:41923/?token=secret_tok_987654",
            "http://localhost:41923/?token=secret_tok_987654",
            "http://127.0.0.1:41923/",
            "http://127.0.0.1:41923/admin?token=secret_tok_987654",
            "http://user:pass@127.0.0.1:41923/?token=secret_tok_987654",
        )
        for (bad in badLinks) {
            assertTrue("Must reject $bad", DshProtocolProfile.validatePairingLink(bad).isFailure)
        }
    }

    @Test
    fun `B10-02 B10-03 B10-04 grades readiness honestly, decodes composite model object, and guards epoch`() {
        val catalogOnly = DshProtocolProfile.evaluateStage(
            hostPaired = true,
            accountSignedIn = true,
            catalogReadable = true,
            sessionCreateVerified = false,
            streamFollowVerified = false,
            selectModelVerified = false,
        )
        assertEquals(DshCapabilityStage.CATALOG_ONLY, catalogOnly)

        val verified = DshProtocolProfile.evaluateStage(
            hostPaired = true,
            accountSignedIn = true,
            catalogReadable = true,
            sessionCreateVerified = true,
            streamFollowVerified = true,
            selectModelVerified = true,
        )
        assertEquals(DshCapabilityStage.SESSION_PROTOCOL_VERIFIED, verified)

        val sel = DshProtocolProfile.decodeSelectModelObject(
            JSONObject("""{"selected":true,"selection":{"provider":"deepseek","model":"deepseek-reasoner"}}"""),
        ).getOrThrow()
        assertEquals("deepseek", sel.provider)
        assertEquals("deepseek-reasoner", sel.model)
        assertTrue(sel.selected)

        val guard = DshConnectionEpochGuard(initialEpoch = 1L)
        assertTrue(guard.acceptsFrame(1L))
        val epoch2 = guard.advanceEpoch()
        assertEquals(2L, epoch2)
        assertFalse("Stale epoch 1 frame MUST be rejected after re-pairing", guard.acceptsFrame(1L))
        assertTrue(guard.acceptsFrame(2L))
    }

    @Test
    fun `B10-05 B10-06 B10-07 ACP resume strategies and Antigravity production visibility`() {
        val antigravity = AcpPeerProfile.ANTIGRAVITY_PREVIEW
        assertFalse("Antigravity must NEVER be productionVisible", antigravity.productionVisible)
        assertEquals(
            AcpSessionResumeStrategy.UNSUPPORTED_MUST_BRANCH,
            antigravity.resolveResumeStrategy(hasExistingSessionId = true),
        )

        val resumeOnlyPeer = antigravity.copy(supportsResumeSession = true)
        val strat = resumeOnlyPeer.resolveResumeStrategy(hasExistingSessionId = true)
        assertEquals(AcpSessionResumeStrategy.RESUME_WITHOUT_REPLAY, strat)
        assertFalse(resumeOnlyPeer.shouldDeduplicateReplayedHistory(strat))
    }
}
