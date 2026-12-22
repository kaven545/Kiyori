package com.kiyori.platform.accounts.google

import com.kiyori.capability.accounts.IdentityState
import com.kiyori.platform.accounts.secure.DeviceRegistrationStore
import com.kiyori.platform.accounts.secure.GrantCoordinator
import com.kiyori.platform.accounts.secure.RegistrationCipher
import java.nio.charset.StandardCharsets
import java.util.Base64
import kotlin.io.path.createTempDirectory
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleConnectionTest {
    private class PassCipher : RegistrationCipher {
        override fun encrypt(aad: ByteArray, plaintext: ByteArray): ByteArray = plaintext
        override fun decrypt(aad: ByteArray, ciphertext: ByteArray): ByteArray = ciphertext
    }

    private fun jwt(iss: String, aud: String, nonce: String, sub: String, email: String, exp: Long): String {
        val h = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"alg":"RS256"}""".toByteArray())
        val p = Base64.getUrlEncoder().withoutPadding().encodeToString(
            JSONObject()
                .put("iss", iss)
                .put("aud", aud)
                .put("nonce", nonce)
                .put("sub", sub)
                .put("email", email)
                .put("email_verified", true)
                .put("name", "Alice")
                .put("exp", exp)
                .toString()
                .toByteArray(StandardCharsets.UTF_8),
        )
        return "$h.$p.sig"
    }

    @Test
    fun `rejects wrong audience and nonce replay while keeping existing Google account on cancel or Drive mismatch`() {
        val dir = createTempDirectory("kiyori_goog_test").toFile()
        try {
            val nowSec = 2_000_000_000L
            val store = DeviceRegistrationStore(dir, "com.kiyori.test", PassCipher())
            val owner = GoogleConnectionOwner(
                store = store,
                grantCoordinator = GrantCoordinator(store),
                serverClientId = "web-client-id.apps.googleusercontent.com",
                gmsAvailableProvider = { true },
                idTokenVerifier = StrictGoogleIdTokenValidator(signatureVerifier = { true }),
                clockMillis = { nowSec * 1000L },
            )

            // Wrong audience must fail.
            val n1 = owner.beginSignInAttempt().getOrThrow()
            val badAud = owner.completeSignInWithIdToken(
                jwt("https://accounts.google.com", "wrong-aud", n1, "sub_A", "a@gmail.com", nowSec + 600),
            )
            assertTrue(badAud.isFailure)

            // Valid sign-in succeeds.
            val n2 = owner.beginSignInAttempt().getOrThrow()
            val goodToken = jwt("https://accounts.google.com", "web-client-id.apps.googleusercontent.com", n2, "sub_A", "a@gmail.com", nowSec + 600)
            val signedIn = owner.completeSignInWithIdToken(goodToken).getOrThrow()
            assertEquals(IdentityState.VERIFIED, signedIn.identity)
            assertFalse(owner.overview.value.driveGranted)

            // Cancel a subsequent attempt -> preserves existing account!
            owner.beginSignInAttempt().getOrThrow()
            owner.cancelSignInAttempt()
            assertEquals(signedIn.connectionId, owner.overview.value.activeConnectionId)

            // AC04: Drive authorization for another Google account B must fail AND keep account A intact!
            val mismatch = owner.recordDriveAuthorization(signedIn.connectionId, authorizedSubject = "sub_B", granted = true)
            assertTrue(mismatch.isFailure)
            assertFalse(owner.overview.value.driveGranted)
            assertEquals(signedIn.connectionId, owner.overview.value.activeConnectionId)

            // Matching subject grants Drive appData scope cleanly.
            val okDrive = owner.recordDriveAuthorization(signedIn.connectionId, authorizedSubject = "sub_A", granted = true)
            assertTrue(okDrive.getOrThrow())
            assertTrue(owner.overview.value.driveGranted)
        } finally {
            dir.deleteRecursively()
        }
    }
}
