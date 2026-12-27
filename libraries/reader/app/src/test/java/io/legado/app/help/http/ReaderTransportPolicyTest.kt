package io.legado.app.help.http

import io.legado.app.lib.cronet.propagateNonRetryableCronetFailure
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.security.cert.CertificateException
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import okhttp3.OkHttpClient
import org.chromium.net.NetworkException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Offline policy checks. No connection is opened and no global URL handler is installed. */
class ReaderTransportPolicyTest {
    private val route = Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("proxy.invalid", 8080))
    private val selector = object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> = listOf(route, Proxy.NO_PROXY)
        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) = Unit
    }

    @Test
    fun sharedTransportKeepsPlatformTrustAndHostnameChecks() {
        val platform = OkHttpClient()
        val reader = readerTransportBuilder(selector).build()
        val trust = requireNotNull(reader.x509TrustManager)
        val trustedRoots = requireNotNull(platform.x509TrustManager).acceptedIssuers.toSet()
        assertTrue(trustedRoots.isNotEmpty())
        assertEquals(trustedRoots, trust.acceptedIssuers.toSet())
        assertThrows(IllegalArgumentException::class.java) {
            trust.checkServerTrusted(emptyArray(), "RSA")
        }
        assertSame(platform.hostnameVerifier, reader.hostnameVerifier)
        val unverified = SSLContext.getDefault().createSSLEngine().session
        assertFalse(reader.hostnameVerifier.verify("reader.invalid", unverified))
    }

    @Test
    fun explicitProxyPreservesTrustAndRequestTimeouts() {
        val base = readerTransportBuilder(selector).build()
        assertSame(selector, base.proxySelector)
        assertEquals(listOf(route, Proxy.NO_PROXY), base.proxySelector.select(URI("https://reader.invalid")))
        val proxied = base.newBuilder().proxy(route).build()
        assertSame(route, proxied.proxy)
        assertSame(base.hostnameVerifier, proxied.hostnameVerifier)
        assertSame(base.sslSocketFactory, proxied.sslSocketFactory)
        assertSame(base.x509TrustManager, proxied.x509TrustManager)
        assertEquals(15_000, proxied.connectTimeoutMillis)
        assertEquals(15_000, proxied.writeTimeoutMillis)
        assertEquals(60_000, proxied.readTimeoutMillis)
        assertEquals(60_000, proxied.callTimeoutMillis)
    }

    @Test
    fun urlAdapterRejectsIndependentOverridesAndKeepsItsClientPair() {
        val client = readerTransportBuilder(selector).build()
        val connection = ObsoleteUrlFactory(client)
            .open(URI("https://reader.invalid/").toURL(), route) as HttpsURLConnection
        connection.sslSocketFactory = client.sslSocketFactory
        connection.hostnameVerifier = client.hostnameVerifier
        val otherFactory = SSLContext.getInstance("TLS").apply { init(null, null, null) }.socketFactory
        assertThrows(IllegalArgumentException::class.java) { connection.sslSocketFactory = otherFactory }
        assertThrows(IllegalArgumentException::class.java) {
            connection.hostnameVerifier = HostnameVerifier { _, _ -> false }
        }
        assertSame(client.sslSocketFactory, connection.sslSocketFactory)
        assertSame(client.hostnameVerifier, connection.hostnameVerifier)
    }

    @Test
    fun cronetCertificateErrorsSurviveBothCallbackWrappers() {
        val missingName = SSLPeerUnverifiedException("host mismatch")
        val refusedChain = IOException("callback", CertificateException("untrusted chain"))
        fun codedFailure(code: Int, category: Int) = object : NetworkException("unlocalized network failure", IOException()) {
            override fun getErrorCode() = category
            override fun getCronetInternalErrorCode() = code
            override fun immediatelyRetryable() = false
        }
        for (failure in listOf(
            missingName, refusedChain,
            codedFailure(-202, NetworkException.ERROR_CONNECTION_CLOSED),
            codedFailure(-136, NetworkException.ERROR_OTHER),
            IOException("net::ERR_PROXY_CERTIFICATE_INVALID"), IOException("net::ERR_BAD_SSL_CLIENT_AUTH_CERT"),
            IOException("net::ERR_CERT_AUTHORITY_INVALID"), IOException("net::ERR_SSL_PROTOCOL_ERROR")
        )) {
            assertSame(failure, assertThrows(IOException::class.java) { failure.propagateNonRetryableCronetFailure() })
            val wrapped = ExecutionException(failure)
            val propagated = assertThrows(IOException::class.java) { wrapped.propagateNonRetryableCronetFailure() }
            assertSame(wrapped, propagated.cause)
        }
        IOException("unrelated transport failure").propagateNonRetryableCronetFailure()
    }

    @Test
    fun cancellationBeforeOkHttpCallIsMarkedCannotRetry() {
        val callback = IOException("Cronet Request Canceled")
        val coroutine = CancellationException("cancelled")
        for (failure in listOf(callback, coroutine, ExecutionException(callback), ExecutionException(coroutine))) {
            val stopped = assertThrows(IOException::class.java) {
                failure.propagateNonRetryableCronetFailure()
            }
            if (failure === callback) assertSame(callback, stopped) else assertSame(failure, stopped.cause)
        }
    }
}
