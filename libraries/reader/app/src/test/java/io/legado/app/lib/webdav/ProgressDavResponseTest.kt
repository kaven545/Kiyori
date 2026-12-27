package io.legado.app.lib.webdav

import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressDavResponseTest {
    private fun reply(status: Int, body: String, path: String = "private.json") = Response.Builder()
        .request(Request.Builder().url("https://example.invalid/$path").build())
        .protocol(Protocol.HTTP_1_1).code(status).message("ObjectNotFound")
        .body(body.toResponseBody()).build()

    @Test
    fun onlyFile404CanBeCheckedForAbsence() {
        assertArrayEquals("{}".toByteArray(), reply(200, "{}").progressBytes())
        assertNull(reply(404, "other").progressBytes())
        for (code in listOf(204, 206, 302, 401, 403, 503)) {
            val error = assertThrows(WebDavException::class.java) {
                reply(code, "404 ObjectNotFound").progressBytes()
            }
            assertEquals("WebDAV GET $code", error.message)
        }
    }

    @Test
    fun oversizedMetadataIsNotAcceptedAsProgressOrAbsence() {
        val oversized = "a".repeat(1024 * 1024 + 1)
        assertThrows(WebDavException::class.java) { reply(200, oversized).progressBytes() }
        assertThrows(WebDavException::class.java) { reply(207, oversized).isProgressDirectoryResponse() }
    }

    @Test
    fun directoryMustMatchDavNamespaceStatusAndPath() {
        val xml = """<multistatus xmlns="DAV:"><response><href>/books/</href>
            <propstat><prop><resourcetype><collection/></resourcetype></prop>
            <status>HTTP/1.1 200 OK</status></propstat></response></multistatus>"""
        fun accepted(body: String) = reply(207, body, "books/").isProgressDirectoryResponse()
        assertTrue(accepted(xml))
        assertTrue(accepted(xml.replace("<collection/>", """<d:collection xmlns:d="DAV:"/>""")))
        assertFalse(accepted(xml.replace("200", "403")))
        assertFalse(accepted(xml.replace("HTTP/1.1", "bad")))
        assertFalse(accepted(xml.replace("/books/", "/another/")))
        assertFalse(accepted(xml.replace("<collection/>", """<collection xmlns="urn:other"/>""")))
    }
}
