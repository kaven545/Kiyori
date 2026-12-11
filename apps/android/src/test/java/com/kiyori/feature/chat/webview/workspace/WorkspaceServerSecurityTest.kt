package com.kiyori.feature.chat.webview.workspace

import java.io.File
import java.net.InetAddress
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceServerSecurityTest {

    @Test
    fun `trusted workspace origin accepts only loopback on configured port`() {
        assertTrue(WorkspaceServerSecurity.isTrustedWorkspaceOrigin("http://127.0.0.1:18093", 18093))
        assertTrue(WorkspaceServerSecurity.isTrustedWorkspaceOrigin("http://localhost:18093", 18093))
        assertFalse(WorkspaceServerSecurity.isTrustedWorkspaceOrigin("http://127.0.0.1:8080", 18093))
        assertFalse(WorkspaceServerSecurity.isTrustedWorkspaceOrigin("https://127.0.0.1:18093", 18093))
        assertFalse(WorkspaceServerSecurity.isTrustedWorkspaceOrigin("http://evil.example.com", 18093))
        assertFalse(WorkspaceServerSecurity.isTrustedWorkspaceOrigin("http://127.0.0.1:18093/path", 18093))
        assertFalse(WorkspaceServerSecurity.isTrustedWorkspaceOrigin("null", 18093))
    }

    @Test
    fun `proxy target validation blocks loopback private link-local metadata and non-http schemes`() {
        val fakeDns: (String) -> Array<InetAddress> = { host ->
            when (host) {
                "public.example.com" -> arrayOf(InetAddress.getByName("93.184.216.34"))
                "rebind-loopback.example.com" -> arrayOf(InetAddress.getByName("127.0.0.1"))
                "rebind-private.example.com" -> arrayOf(InetAddress.getByName("192.168.1.1"))
                "rebind-meta.example.com" -> arrayOf(InetAddress.getByName("169.254.169.254"))
                "rebind-v6-loopback.example.com" -> arrayOf(InetAddress.getByName("::1"))
                "rebind-v6-ula.example.com" -> arrayOf(InetAddress.getByName("fc00::1"))
                else -> arrayOf(InetAddress.getByName(host))
            }
        }

        assertTrue(
            WorkspaceServerSecurity.validateProxyTargetUrl("https://public.example.com/api", fakeDns)
                is WorkspaceServerSecurity.ProxyTargetValidation.Allowed
        )
        assertTrue(
            WorkspaceServerSecurity.validateProxyTargetUrl("http://127.0.0.1:18094/api/health", fakeDns)
                is WorkspaceServerSecurity.ProxyTargetValidation.Rejected
        )
        assertTrue(
            WorkspaceServerSecurity.validateProxyTargetUrl("http://localhost:18094/api/health", fakeDns)
                is WorkspaceServerSecurity.ProxyTargetValidation.Rejected
        )
        assertTrue(
            WorkspaceServerSecurity.validateProxyTargetUrl("http://rebind-loopback.example.com/", fakeDns)
                is WorkspaceServerSecurity.ProxyTargetValidation.Rejected
        )
        assertTrue(
            WorkspaceServerSecurity.validateProxyTargetUrl("http://rebind-private.example.com/", fakeDns)
                is WorkspaceServerSecurity.ProxyTargetValidation.Rejected
        )
        assertTrue(
            WorkspaceServerSecurity.validateProxyTargetUrl("http://rebind-meta.example.com/latest/meta-data", fakeDns)
                is WorkspaceServerSecurity.ProxyTargetValidation.Rejected
        )
        assertTrue(
            WorkspaceServerSecurity.validateProxyTargetUrl("http://rebind-v6-loopback.example.com/", fakeDns)
                is WorkspaceServerSecurity.ProxyTargetValidation.Rejected
        )
        assertTrue(
            WorkspaceServerSecurity.validateProxyTargetUrl("http://rebind-v6-ula.example.com/", fakeDns)
                is WorkspaceServerSecurity.ProxyTargetValidation.Rejected
        )
        assertTrue(
            WorkspaceServerSecurity.validateProxyTargetUrl("file:///etc/passwd", fakeDns)
                is WorkspaceServerSecurity.ProxyTargetValidation.Rejected
        )
        assertTrue(
            WorkspaceServerSecurity.validateProxyTargetUrl("https://user:pass@public.example.com/", fakeDns)
                is WorkspaceServerSecurity.ProxyTargetValidation.Rejected
        )
    }

    @Test
    fun `workspace lease token and port matching enforce strict same-port isolation`() {
        val token = WorkspaceServerSecurity.generateSessionToken()
        assertTrue(WorkspaceServerSecurity.constantTimeEquals(token, token))
        assertFalse(WorkspaceServerSecurity.constantTimeEquals(token, "${token}x"))
        assertTrue(WorkspaceServerSecurity.isWorkspaceServerUrl("http://127.0.0.1:8093/index.html", 8093))
        assertFalse(WorkspaceServerSecurity.isWorkspaceServerUrl("http://127.0.0.1:19999/index.html", 8093))
        assertFalse(WorkspaceServerSecurity.isWorkspaceServerUrl("https://127.0.0.1:8093/index.html", 8093))
    }

    @Test
    fun `parseByteRange and BoundedFileInputStream serve exact slices`() {
        val tempFile = Files.createTempFile("ws_range_", ".bin").toFile()
        try {
            val content = "0123456789abcdefghij".toByteArray(Charsets.US_ASCII)
            tempFile.writeBytes(content)

            val partial = WorkspaceServerSecurity.parseByteRange("bytes=5-14", content.size.toLong())
            assertTrue(partial is WorkspaceServerSecurity.ByteRangeResult.Partial)
            val range = partial as WorkspaceServerSecurity.ByteRangeResult.Partial
            assertEquals(5L, range.start)
            assertEquals(14L, range.endInclusive)
            assertEquals(10L, range.length)

            val slice = BoundedFileInputStream(tempFile, range.start, range.length).use { it.readBytes() }
            assertArrayEquals("56789abcde".toByteArray(Charsets.US_ASCII), slice)

            val suffix = WorkspaceServerSecurity.parseByteRange("bytes=-4", content.size.toLong())
                as WorkspaceServerSecurity.ByteRangeResult.Partial
            assertEquals(16L, suffix.start)
            assertEquals(19L, suffix.endInclusive)

            assertEquals(
                WorkspaceServerSecurity.ByteRangeResult.Unsatisfiable,
                WorkspaceServerSecurity.parseByteRange("bytes=999-1000", content.size.toLong())
            )
        } finally {
            tempFile.delete()
        }
    }
}
