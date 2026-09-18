package com.ai.assistance.operit.ui.features.documents

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DocumentOfficeInvocationTest {
    private fun invocation(name: String = ".uno:Bold") = DocumentOfficeInvocation(DocumentOfficeCommand(1, name))
    private fun response(name: String, success: Any? = true): ByteArray = JSONObject().put("commandName", name)
        .apply { if (success != null) put("success", success) }.toString().toByteArray(Charsets.UTF_8)

    @Test fun `same named operations have different identities and late result cannot complete replacement`() {
        val first = invocation(); val second = invocation()
        assertNotEquals(first.uri, second.uri)
        assertTrue(first.uri.startsWith(".uno:Bold?KiyoriInvocation:string="))
        assertNull(second.accept(response(first.uri)))
        assertNull(second.accept(response(".uno:Bold")))
        assertTrue(requireNotNull(second.accept(response(second.uri))).changed)
    }

    @Test fun `DONTKNOW false and string success never claim completed`() {
        val invocation = invocation()
        for (success in listOf(null, false, "true", 1)) {
            assertThrows(IllegalStateException::class.java) { invocation.accept(response(invocation.uri, success)) }
        }
    }

    @Test fun `selection completion is distinct from content modification`() {
        val select = invocation(".uno:SelectAll")
        assertFalse(requireNotNull(select.accept(response(select.uri))).changed)
    }

    @Test fun `special commands and reserved or malformed parameters cannot enter transport`() {
        for (name in listOf(".uno:Save", ".uno:InsertText", ".uno:Paste", ".uno:TransformDialog", ".uno:SidebarShow", ".uno:Bold?other=1")) {
            assertThrows(IllegalArgumentException::class.java) { invocation(name) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            DocumentOfficeInvocation(DocumentOfficeCommand(1, ".uno:Bold", mapOf("KiyoriInvocation" to DocumentOfficeArgument.Text("forged"))))
        }
        for (text in listOf("", "\u0000", "\uD800", "x".repeat(16385))) {
            assertThrows(IllegalArgumentException::class.java) {
                documentOfficeCommitBytes(text)
            }
        }
        assertEquals("中文😀\n输入", documentOfficeCommitBytes("中文😀\n输入").toString(Charsets.UTF_8))
        assertTrue(DocumentOfficeInvocation.textCommit().uri.startsWith(".uno:Paste?"))
    }

    @Test fun `malformed UTF8 JSON and oversized results are rejected`() {
        val invocation = invocation()
        assertThrows(java.nio.charset.MalformedInputException::class.java) { invocation.accept(byteArrayOf(0xc0.toByte(), 0x80.toByte())) }
        assertThrows(org.json.JSONException::class.java) { invocation.accept("{".toByteArray()) }
        assertThrows(IllegalArgumentException::class.java) { invocation.accept(ByteArray(65537)) }
    }
}
