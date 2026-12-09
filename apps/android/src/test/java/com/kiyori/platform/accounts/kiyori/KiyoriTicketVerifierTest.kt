package com.kiyori.platform.accounts.kiyori

import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class KiyoriTicketVerifierTest {
    private val signingKey = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()
    private val verifier = KiyoriTicketVerifier("v1=${accountEncode(signingKey.public.encoded)}")
    private val issuedAt = 1_800_000_000L
    private val expiresAt = issuedAt + 60

    @Test
    fun signedTicketIsAcceptedOnlyBeforeItsExpiry() {
        val ticket = issue()
        val verified = verifier.verify(ticket, "user", "device", "thumbprint", expiresAt - 1)
        assertEquals(setOf(MODEL_TOOL_ENTITLEMENT), verified.modules)
        assertEquals("thumbprint", verified.deviceThumbprint)
        assertEquals(expiresAt, verified.validUntil)

        val expired = assertThrows(AccountRequestException::class.java) {
            verifier.verify(ticket, "user", "device", "thumbprint", expiresAt)
        }
        assertEquals("license_expired", expired.code)
    }

    @Test
    fun rejectsDifferentDeviceKeyAndOlderRevision() {
        val ticket = issue()
        assertThrows(IllegalArgumentException::class.java) {
            verifier.verify(ticket, "user", "device", "replacement", issuedAt)
        }
        assertThrows(IllegalArgumentException::class.java) {
            verifier.verify(ticket, "user", "device", "thumbprint", issuedAt, "license", 3)
        }
    }

    @Test
    fun rejectsUnknownKeyAndAlteredSignature() {
        assertThrows(IllegalArgumentException::class.java) {
            verifier.verify(issue(keyId = "retired"), "user", "device", "thumbprint", issuedAt)
        }
        assertThrows(IllegalArgumentException::class.java) {
            verifier.verify(issue(tamper = true), "user", "device", "thumbprint", issuedAt)
        }
    }

    private fun issue(keyId: String = "v1", tamper: Boolean = false): String {
        val header = JSONObject().put("alg", "ES256").put("kid", keyId).put("typ", "kiyori-entitlement+jwt")
        val claims = JSONObject()
            .put("iss", "kiyori-account")
            .put("aud", JSONArray(listOf("kiyori-android-entitlements")))
            .put("schema", 1)
            .put("sub", "user")
            .put("device_id", "device")
            .put("device_key_thumbprint", "thumbprint")
            .put("license_id", "license")
            .put("entitlement_revision", 2)
            .put("entitlements", JSONArray(listOf(MODEL_TOOL_ENTITLEMENT)))
            .put("iat", issuedAt)
            .put("nbf", issuedAt)
            .put("exp", expiresAt)
        val input = "${accountEncode(header.toString().toByteArray())}.${accountEncode(claims.toString().toByteArray())}"
        val signed = Signature.getInstance("SHA256withECDSAinP1363Format").apply {
            initSign(signingKey.private)
            update(input.toByteArray(Charsets.US_ASCII))
        }.sign()
        if (tamper) signed[0] = (signed[0].toInt() xor 1).toByte()
        return "$input.${accountEncode(signed)}"
    }
}
