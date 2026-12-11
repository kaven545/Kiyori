package com.webtoapp.core.webview

import android.app.Application
import java.io.IOException
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class TlsAlpnCompatTest {
    interface LegacyAlpn {
        fun setAlpnProtocols(protocols: ByteArray)
        fun getAlpnSelectedProtocol(): ByteArray?
    }

    @Test fun legacySocketUsesTheSameOrderedProtocolOfferAndNegotiatedResult() {
        val socket = mock(SSLSocket::class.java, withSettings().extraInterfaces(LegacyAlpn::class.java))
        val legacy = socket as LegacyAlpn
        `when`(legacy.getAlpnSelectedProtocol()).thenReturn("h2".toByteArray())
        TlsAlpnCompat.configure(socket, arrayOf("h2", "http/1.1"))
        verify(legacy).setAlpnProtocols(byteArrayOf(2, 104, 50, 8, 104, 116, 116, 112, 47, 49, 46, 49))
        assertEquals("h2", TlsAlpnCompat.selectedProtocol(socket))
        `when`(legacy.getAlpnSelectedProtocol()).thenReturn(byteArrayOf())
        assertNull(TlsAlpnCompat.selectedProtocol(socket))
    }

    @Test fun invalidOrUnsupportedLegacyOffersFailExplicitly() {
        listOf("", "x".repeat(256), "协议").forEach { protocol ->
            assertThrows(IllegalArgumentException::class.java) { TlsAlpnCompat.encodeProtocols(arrayOf(protocol)) }
        }
        val unsupported = mock(SSLSocket::class.java)
        assertThrows(IOException::class.java) { TlsAlpnCompat.configure(unsupported, arrayOf("h2")) }
        verify(unsupported).close()
    }

    @Test @Config(sdk = [29]) fun modernSocketUsesThePublicApiAndKeepsOtherParameters() {
        val socket = mock(SSLSocket::class.java)
        val parameters = SSLParameters().apply { endpointIdentificationAlgorithm = "HTTPS" }
        `when`(socket.sslParameters).thenReturn(parameters)
        `when`(socket.applicationProtocol).thenReturn("h2")
        TlsAlpnCompat.configure(socket, arrayOf("h2", "http/1.1"))
        verify(socket).sslParameters = parameters
        assertArrayEquals(arrayOf("h2", "http/1.1"), parameters.applicationProtocols)
        assertEquals("HTTPS", parameters.endpointIdentificationAlgorithm)
        assertEquals("h2", TlsAlpnCompat.selectedProtocol(socket))
    }
}
