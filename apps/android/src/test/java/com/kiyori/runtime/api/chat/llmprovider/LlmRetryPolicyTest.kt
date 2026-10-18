package com.kiyori.runtime.api.chat.llmprovider

import java.io.IOException
import java.security.cert.CertPathValidatorException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import org.junit.Assert.assertEquals
import org.junit.Test

class LlmRetryPolicyTest {
    @Test
    fun handshakeClosureHasOnlyOneRetryButOrdinaryConnectionRetainsConfiguredLimit() {
        assertEquals(1, LlmRetryPolicy.connectionRetryLimit(SSLHandshakeException("connection closed"), 5))
        assertEquals(0, LlmRetryPolicy.connectionRetryLimit(SSLHandshakeException("closed"), 0))
        assertEquals(5, LlmRetryPolicy.connectionRetryLimit(IOException("connection refused"), 5))
    }

    @Test
    fun invalidCertificateAndHostIdentityNeverRetry() {
        assertEquals(0, LlmRetryPolicy.connectionRetryLimit(SSLPeerUnverifiedException("host mismatch"), 5))
        val certificateFailure = SSLHandshakeException("certificate validation failed").apply {
            initCause(IOException("wrapped", CertPathValidatorException("untrusted")))
        }
        assertEquals(0, LlmRetryPolicy.connectionRetryLimit(certificateFailure, 5))
    }
}
