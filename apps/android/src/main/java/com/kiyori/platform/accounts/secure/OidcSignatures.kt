package com.kiyori.platform.accounts.secure

import android.content.Context
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.crypto.RSASSAVerifier
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.KeyUse
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jwt.SignedJWT
import okhttp3.OkHttpClient
import okhttp3.Request

/** Only provider-owned key sets are allowed. Never follow a key URL supplied in a JWT. */
internal object OidcSignatures {
    private val directClient: OkHttpClient by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()
    }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var routedClient: OkHttpClient? = null

    fun configureContext(context: Context) {
        val ctx = context.applicationContext
        if (appContext == null) {
            appContext = ctx
        }
    }

    private fun httpClient(): OkHttpClient {
        routedClient?.let { return it }
        val ctx = appContext ?: return directClient
        return synchronized(this) {
            routedClient ?: runCatching {
                KiyoriNetworkProxyManager.getInstance(ctx)
                    .applyDynamicRoute(
                        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false),
                        KiyoriNetworkModule.APP_SERVICES,
                    )
                    .build()
            }.getOrDefault(directClient).also { routedClient = it }
        }
    }

    fun google(token: String) = verify(token) { keys("https://www.googleapis.com/oauth2/v3/certs") }
    fun openAi(token: String) = verify(token) { keys("https://auth.openai.com/.well-known/jwks.json") }

    private fun keys(url: String): JWKSet =
        httpClient().newCall(Request.Builder().url(url).build()).execute().use {
            check(it.isSuccessful)
            val body = it.peekBody(262145).bytes()
            require(body.size <= 262144)
            JWKSet.parse(body.toString(Charsets.UTF_8))
        }

    internal fun verify(token: String, fetch: () -> JWKSet): Boolean = runCatching {
        require(token.length <= 65536)
        val jwt = SignedJWT.parse(token)
        val header = jwt.header
        require(header.algorithm == JWSAlgorithm.RS256 && header.isBase64URLEncodePayload)
        val kid = requireNotNull(header.keyID).also { require(it.isNotBlank()) }
        val key = fetch().keys.single { it.keyID == kid } as RSAKey
        require(!key.isPrivate && (key.keyUse == null || key.keyUse == KeyUse.SIGNATURE))
        require(key.algorithm == null || key.algorithm == JWSAlgorithm.RS256)
        jwt.verify(RSASSAVerifier(key.toRSAPublicKey()))
    }.getOrDefault(false)
}
