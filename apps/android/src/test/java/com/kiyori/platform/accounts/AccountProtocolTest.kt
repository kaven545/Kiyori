package com.kiyori.platform.accounts

import com.kiyori.platform.accounts.chatgpt.DefaultChatGptIdTokenValidator
import com.kiyori.platform.accounts.chatgpt.LoopbackCallbackReceiver
import com.kiyori.platform.accounts.deepseek.DeepSeekAccountBridge
import com.kiyori.platform.accounts.deepseek.LocalDshClient
import com.kiyori.platform.accounts.secure.OidcSignatures
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountProtocolTest {
    @Test
    fun dshBrowserLaunchRequiresTheExactAuthorizationRoute() {
        val login = "https://platform.deepseek.com/dsh/authorize"
        assertTrue(DeepSeekAccountBridge.isAllowedAuthorizeUrl("$login?state=test"))
        listOf("$login/other", "$login#login", "https://platform.deepseek.com/redirect",
            "https://platform.deepseek.com.example.org/dsh/authorize",
            "https://user@platform.deepseek.com/dsh/authorize", "http://127.0.0.1:4200/dsh/authorize",
        ).forEach { assertFalse(DeepSeekAccountBridge.isAllowedAuthorizeUrl(it)) }
    }

    @Test fun signedIdentityRequiresTrustedKeyExactIssuerAudienceAndNonce() {
        val issuer = "https://auth.openai.com"
        val key = RSAKeyGenerator(2048).keyID("test").generate()
        val trusted = JWKSet(key.toPublicJWK())
        fun token(iss: String, multiple: Boolean = false): String {
            val claims = JWTClaimsSet.Builder().issuer(iss).subject("test-user").claim("nonce", "abc")
                .audience(if (multiple) listOf("test-client", "other") else listOf("test-client"))
                .expirationTime(Date(System.currentTimeMillis() + 600000)).build()
            val jwt = SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(), claims)
            jwt.sign(RSASSASigner(key))
            return jwt.serialize()
        }
        val validator = DefaultChatGptIdTokenValidator(signatureVerifier = { OidcSignatures.verify(it) { trusted } })
        val good = token(issuer)
        assertTrue(validator.verify(good, "test-client", "abc").isSuccess)
        assertTrue(validator.verify(good, "test-client", "wrong").isFailure)
        assertTrue(validator.verify(token("$issuer.example"), "test-client", "abc").isFailure)
        assertTrue(validator.verify(token(issuer, true), "test-client", "abc").isFailure)
        assertFalse(OidcSignatures.verify(good) { JWKSet() })
        assertFalse(OidcSignatures.verify(good.substringBeforeLast('.') + ".sig") { trusted })
    }

    @Test fun malformedOrWrongCallbacksDoNotConsumeRealAttempt() = runBlocking {
        LoopbackCallbackReceiver(timeoutMillis = 5000).use { listener ->
            val result = async(Dispatchers.IO) { listener.awaitCallback("stateA").getOrThrow() }
            fun send(query: String) = Socket("127.0.0.1", listener.port).use { socket ->
                socket.soTimeout = 3000
                socket.getOutputStream().write(
                    "GET /auth/callback?$query HTTP/1.1\r\nHost: 127.0.0.1:${listener.port}\r\n\r\n".toByteArray(),
                )
                socket.getInputStream().bufferedReader().readText()
            }
            assertTrue(send("state=stateB&code=secret").startsWith("HTTP/1.1 400"))
            assertTrue(send("state=stateA&state=stateA").startsWith("HTTP/1.1 400"))
            assertTrue(send("state=stateA&code=%xx").startsWith("HTTP/1.1 400"))
            assertTrue(send("state=stateA").startsWith("HTTP/1.1 400"))
            val reply = send("state=stateA&code=secret&client_id=test-client")
            assertTrue(reply.startsWith("HTTP/1.1 200"))
            assertFalse(reply.contains("secret"))
            assertEquals("test-client", result.await().issuedClientId)
        }
    }

    @Test fun dshPairingChecksOriginCookieRpcAndProfileBeforePublishingLogin() = runBlocking {
        val bridge = DeepSeekAccountBridge(LocalDshClient("0.1.0"))
        assertTrue(bridge.pair("https://example.com/?token=test").isFailure)
        assertFalse(DeepSeekAccountBridge.isAllowedAuthorizeUrl("https://example.deepseek.com/oauth"))
        assertFalse(DeepSeekAccountBridge.isAllowedAuthorizeUrl("https://platform.deepseek.com:8443/oauth"))
        MockWebServer().use { server ->
            server.start()
            val authority = "127.0.0.1:${server.port}"
            val suffix = Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(authority.toByteArray()),
            )
            val cookie = "dsh-auth-$suffix=v1.local-test"
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if (request.method == "GET") return MockResponse().setResponseCode(303)
                        .addHeader("Set-Cookie", "$cookie; Path=/; HttpOnly; SameSite=Strict")
                        .addHeader("Location", "./")
                    if (request.getHeader("Cookie") != cookie) return MockResponse().setResponseCode(401)
                    val sent = JSONObject(request.body.readUtf8())
                    val value = when (request.path) {
                        "/api/account/getState" -> JSONObject().put("status", "credential-stored")
                        "/api/account/getProfile" -> JSONObject().put("status", "ready")
                            .put("value", JSONObject().put("id", "masked-subject"))
                        "/api/account/hasRunningAccountTasks" -> false
                        "/api/account/signOut" -> JSONObject().put("status", "signed-out")
                        else -> return MockResponse().setResponseCode(404)
                    }
                    return MockResponse().setBody(JSONObject().put("type", "server-response")
                        .put("rpcId", sent.getString("rpcId"))
                        .put("result", JSONObject().put("ok", true).put("value", value)).toString())
                }
            }
            bridge.pair("http://$authority/?token=local-pairing-test").getOrThrow()
            assertTrue(bridge.overview.value.activeRegistration?.hasInferenceGrant == true)
            assertFalse(bridge.overview.value.toString().contains("masked-subject"))
            bridge.signOut().getOrThrow()
            assertNull(bridge.overview.value.activeRegistration)
            bridge.disconnectHost()
            assertFalse(bridge.overview.value.hostAvailable)
        }
    }
}
