package com.kiyori.platform.accounts.chatgpt

import com.kiyori.capability.accounts.ChatGptEligibilityMode
import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.accounts.GrantState
import com.kiyori.platform.accounts.secure.DeviceRegistrationStore
import com.kiyori.platform.accounts.secure.GrantCoordinator
import com.kiyori.platform.accounts.secure.RegistrationCipher
import java.nio.charset.StandardCharsets
import java.util.Base64
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatGptAuthorizationTest {
    private class PassCipher : RegistrationCipher {
        override fun encrypt(aad: ByteArray, plaintext: ByteArray): ByteArray = plaintext
        override fun decrypt(aad: ByteArray, ciphertext: ByteArray): ByteArray = ciphertext
    }

    private fun fakeIdToken(sub: String, aud: String, nonce: String, email: String, workspace: String): String {
        val header = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"alg":"RS256"}""".toByteArray())
        val payloadJson = JSONObject()
            .put("iss", "https://auth.openai.com")
            .put("sub", sub)
            .put("aud", aud)
            .put("nonce", nonce)
            .put("exp", (System.currentTimeMillis() / 1000L) + 3600L)
            .put("email", email)
            .put("workspace_name", workspace)
            .toString()
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString(payloadJson.toByteArray(StandardCharsets.UTF_8))
        return "$header.$payload.sig"
    }

    @Test
    fun `rejects missing issued client_id, relogin client mismatch, and keeps multi-workspace registrations isolated`() = runBlocking {
        val dir = createTempDirectory("kiyori_cgpt_test").toFile()
        try {
            val store = DeviceRegistrationStore(dir, "com.kiyori.test", PassCipher())
            val coordinator = GrantCoordinator(store)
            var nextTokenResponse: ChatGptTokenExchangeResponse? = null
            val fakeHttp = object : ChatGptOAuthHttpClient {
                override suspend fun exchangeAuthorizationCode(
                    tokenEndpoint: String,
                    clientId: String,
                    code: String,
                    redirectUri: String,
                    codeVerifier: String,
                    resource: String,
                ): Result<ChatGptTokenExchangeResponse> = Result.success(requireNotNull(nextTokenResponse))

                override suspend fun refreshToken(
                    tokenEndpoint: String,
                    clientId: String,
                    refreshToken: String,
                    resource: String,
                ): Result<ChatGptTokenExchangeResponse> = Result.failure(UnsupportedOperationException())

                override suspend fun revokeRefreshToken(
                    revocationEndpoint: String,
                    clientId: String,
                    refreshToken: String,
                ): Boolean = true
            }
            val owner = ChatGptConnectionOwner(
                store = store,
                grantCoordinator = coordinator,
                eligibilityMode = ChatGptEligibilityMode.LOCAL_PERSONAL_OR_OSS,
                approvedPrivateClientId = null,
                oauthClient = fakeHttp,
                idTokenValidator = DefaultChatGptIdTokenValidator(signatureVerifier = { true }),
            )

            // 1. Missing issued client_id on initial dynamic registration must fail.
            val req0 = owner.createLoginAttempt("http://127.0.0.1:41000/auth/callback").getOrThrow()
            assertTrue(req0.authorizeUrl.contains("client_id=dynamic_agent_client"))
            assertTrue(req0.authorizeUrl.contains("agent_name_hint=Kiyori"))
            val missingClient = owner.completeCallback(
                LoopbackCallbackPayload(code = "c0", state = req0.state, error = null, errorDescription = null, issuedClientId = null),
            )
            assertTrue(missingClient.isFailure)

            // 2. Register Workspace A with same email.
            val reqA = owner.createLoginAttempt("http://127.0.0.1:41001/auth/callback").getOrThrow()
            nextTokenResponse = ChatGptTokenExchangeResponse(
                accessToken = "tok_A",
                refreshToken = "ref_A",
                idToken = fakeIdToken("sub_shared", "issued_client_A", reqA.nonce, "dev@example.com", "Workspace A"),
                expiresInSeconds = 3600L,
                grantedScopes = setOf("openid", "profile", "email", "chatgpt.tokens.use.direct"),
            )
            val regA = owner.completeCallback(
                LoopbackCallbackPayload("codeA", reqA.state, null, null, "issued_client_A"),
            ).getOrThrow()
            assertEquals(GrantState.GRANTED, regA.grant)
            assertEquals("Workspace A", regA.workspaceLabel)

            // A second browser transaction must not invalidate a verified saved registration.
            owner.createLoginAttempt("http://127.0.0.1:41004/auth/callback", regA.connectionId).getOrThrow()
            assertEquals("REAUTHORIZE", owner.overview.value.attemptMessageCode)
            assertTrue(owner.overview.value.activeRegistration?.hasInferenceGrant == true)
            owner.cancelActiveAttempt()
            assertEquals(regA.connectionId, owner.overview.value.activeConnectionId)
            assertTrue(owner.overview.value.activeRegistration?.hasInferenceGrant == true)

            // 3. Register Workspace B with same email + different issued client -> must remain distinct registration!
            val reqB = owner.createLoginAttempt("http://127.0.0.1:41002/auth/callback").getOrThrow()
            nextTokenResponse = ChatGptTokenExchangeResponse(
                accessToken = "tok_B",
                refreshToken = "ref_B",
                idToken = fakeIdToken("sub_shared", "issued_client_B", reqB.nonce, "dev@example.com", "Workspace B"),
                expiresInSeconds = 3600L,
                grantedScopes = setOf("openid", "profile", "email"), // Identity only!
            )
            val regB = owner.completeCallback(
                LoopbackCallbackPayload("codeB", reqB.state, null, null, "issued_client_B"),
            ).getOrThrow()
            assertEquals(GrantState.IDENTITY_ONLY, regB.grant)
            assertEquals(2, owner.overview.value.registrations.size)
            assertTrue(regA.connectionId != regB.connectionId)

            // 4. Relogin for Workspace A returning different client_id must be rejected.
            val reloginA = owner.createLoginAttempt("http://127.0.0.1:41003/auth/callback", reloginConnectionId = regA.connectionId).getOrThrow()
            val mismatch = owner.completeCallback(
                LoopbackCallbackPayload("codeX", reloginA.state, null, null, "wrong_client_Z"),
                reloginConnectionId = regA.connectionId,
            )
            assertTrue(mismatch.isFailure)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `parses ChatGPT models catalog filtering visibility list and preserving server order`() {
        val raw = """
            {
              "catalog_version": "2026-12-22",
              "models": [
                {"slug": "gpt-5.6", "display_name": "GPT-5.6", "visibility": "list", "supported_reasoning_levels": ["low", "medium", "high"]},
                {"slug": "internal-hidden", "display_name": "Hidden", "visibility": "hide"},
                {"slug": "gpt-5.2-codex", "display_name": "GPT-5.2 Codex", "visibility": "list", "input_modalities": ["text", "image"]}
              ]
            }
        """.trimIndent()
        val catalog = ChatGptCatalogClient.parseCatalogResponse(ConnectionId("c1"), 1L, raw, 5000L)
        assertEquals(listOf("gpt-5.6", "gpt-5.2-codex"), catalog.models.map { it.slug })
        assertEquals(listOf("GPT-5.6", "GPT-5.2 Codex"), catalog.models.map { it.displayName })
        assertEquals(listOf(0, 1), catalog.models.map { it.serverOrder })
        assertTrue(catalog.models[1].supportsVision)
    }
}
