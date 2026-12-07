package com.kiyori.feature.documents

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DocumentOfficeInvocationTest {
    @Test fun `native notes and fields are body edits and reject dialog or argument substitution`() {
        DocumentOfficeInsertFields.forEach { name ->
            val command = DocumentOfficeCommand(1, name)
            val request = DocumentOfficeInvocation(command)
            val result = requireNotNull(request.accept(response(request.uri)))
            assertTrue(result.changed)
            assertTrue(result.viewChanged)
            assertEquals("{}", command.toUnoArgumentsJson())
            assertThrows(IllegalArgumentException::class.java) {
                DocumentOfficeInvocation(command.copy(arguments = mapOf("Text" to DocumentOfficeArgument.Text("substitution"))))
            }
        }
        assertThrows(IllegalArgumentException::class.java) { invocation(".uno:InsertFootnoteDialog") }
        assertThrows(IllegalArgumentException::class.java) { invocation(".uno:InsertDateFieldVar") }
    }

    @Test fun `layout commands refresh geometry without claiming body changes and reject unbounded viewport`() {
        val arguments = mapOf("WidthTwips" to DocumentOfficeArgument.IntegerNumber(5400),
            "HeightTwips" to DocumentOfficeArgument.IntegerNumber(10800))
        for (command in listOf(DocumentOfficeCommand(1, ".uno:BrowseView", arguments), DocumentOfficeCommand(1, ".uno:PrintLayout"))) {
            val invocation = DocumentOfficeInvocation(command)
            val result = requireNotNull(invocation.accept(response(invocation.uri)))
            assertFalse(result.changed)
            assertTrue(result.viewChanged)
        }
        for (args in listOf(arguments + ("WidthTwips" to DocumentOfficeArgument.IntegerNumber(1919)),
                arguments + ("HeightTwips" to DocumentOfficeArgument.IntegerNumber(86401)),
                arguments + ("WidthTwips" to DocumentOfficeArgument.Text("5400")),
                arguments + ("Other" to DocumentOfficeArgument.Flag(true)))) {
            assertThrows(IllegalArgumentException::class.java) { DocumentOfficeInvocation(DocumentOfficeCommand(1, ".uno:BrowseView", args)) }
        }
    }

    @Test fun `font command only accepts bundled families and exact property type`() {
        DocumentOfficeFontFamilies.forEach { family ->
            val command = DocumentOfficeCommand(1, ".uno:CharFontName", mapOf("CharFontName.FamilyName" to DocumentOfficeArgument.Text(family)))
            DocumentOfficeInvocation(command)
            assertEquals(family, JSONObject(command.toUnoArgumentsJson()).getJSONObject("CharFontName.FamilyName").getString("value"))
        }
        for (value in listOf(DocumentOfficeArgument.Text("Arial"), DocumentOfficeArgument.Text("Carlito\"}"), DocumentOfficeArgument.IntegerNumber(1))) {
            assertThrows(IllegalArgumentException::class.java) {
                DocumentOfficeInvocation(DocumentOfficeCommand(1, ".uno:CharFontName", mapOf("CharFontName.FamilyName" to value)))
            }
        }
    }

    @Test fun `table command bounds dimensions flags and preserves native numeric types`() {
        fun arguments(columns: Short = 3, rows: Short = 3, flags: Int = 11) = mapOf(
            "Columns" to DocumentOfficeArgument.ShortNumber(columns), "Rows" to DocumentOfficeArgument.ShortNumber(rows),
            "Flags" to DocumentOfficeArgument.IntegerNumber(flags))
        for (args in listOf(arguments(1, 1, 9), arguments(20, 50, 11))) {
            val command = DocumentOfficeCommand(1, ".uno:InsertTable", args)
            DocumentOfficeInvocation(command)
            val json = JSONObject(command.toUnoArgumentsJson())
            assertEquals("short", json.getJSONObject("Rows").getString("type"))
            assertEquals("long", json.getJSONObject("Flags").getString("type"))
        }
        for (args in listOf(arguments(0), arguments(21), arguments(rows = 51), arguments(flags = 15),
                arguments() + ("Rows" to DocumentOfficeArgument.IntegerNumber(3)),
                arguments() + ("Other" to DocumentOfficeArgument.Flag(true)))) {
            assertThrows(IllegalArgumentException::class.java) { DocumentOfficeInvocation(DocumentOfficeCommand(1, ".uno:InsertTable", args)) }
        }
    }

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

    @Test fun `image command only accepts canonical private input URL and preserves typed argument`() {
        val url = "file:///data/user/0/com.kiyori/no_backup/document_workbench/office-inputs/12345678-abcd-abcd-abcd-123456789abc.png"
        val command = DocumentOfficeCommand(1, ".uno:InsertGraphic", mapOf("FileName" to DocumentOfficeArgument.Text(url)))
        val invocation = DocumentOfficeInvocation(command)
        val json = JSONObject(command.toUnoArgumentsJson()).getJSONObject("FileName")
        assertEquals("string", json.getString("type"))
        assertEquals(url, json.getString("value"))
        assertTrue(requireNotNull(invocation.accept(response(invocation.uri))).changed)
        for (invalid in listOf("https://example.com/a.png", "file:///sdcard/a.png", url.replace("no_backup", "../no_backup"), url.replace(".png", ".svg"))) {
            assertThrows(IllegalArgumentException::class.java) {
                DocumentOfficeInvocation(command.copy(arguments = mapOf("FileName" to DocumentOfficeArgument.Text(invalid))))
            }
        }
        assertThrows(IllegalArgumentException::class.java) { DocumentOfficeInvocation(command.copy(arguments = emptyMap())) }
    }

    @Test fun `formatting arguments keep reviewed types ranges and cannot smuggle unrelated properties`() {
        val commands = listOf(
            DocumentOfficeCommand(1, ".uno:Color", mapOf("Color" to DocumentOfficeArgument.IntegerNumber(0x2979FF))),
            DocumentOfficeCommand(1, ".uno:CharBackColor", mapOf("CharBackColor" to DocumentOfficeArgument.IntegerNumber(-1))),
            DocumentOfficeCommand(1, ".uno:FontHeight", mapOf("FontHeight.Height" to DocumentOfficeArgument.DoubleNumber(12.5))),
            DocumentOfficeCommand(1, ".uno:StyleApply", mapOf("Style" to DocumentOfficeArgument.Text("Heading 1"), "FamilyName" to DocumentOfficeArgument.Text("ParagraphStyles"))),
            DocumentOfficeCommand(1, ".uno:InsertAnnotation", mapOf("Text" to DocumentOfficeArgument.Text("中文😀\n\"批注\""))),
        )
        commands.forEach { command ->
            val invocation = DocumentOfficeInvocation(command)
            assertTrue(requireNotNull(invocation.accept(response(invocation.uri))).changed)
            assertThrows(IllegalArgumentException::class.java) { DocumentOfficeInvocation(command.copy(arguments = command.arguments + ("Unexpected" to DocumentOfficeArgument.Flag(true)))) }
        }
        val height = JSONObject(commands[2].toUnoArgumentsJson()).getJSONObject("FontHeight.Height")
        assertEquals("double", height.getJSONObject("value").getString("type"))
        assertEquals(12.5, height.getJSONObject("value").getDouble("value"), 0.0)
        assertThrows(IllegalArgumentException::class.java) { DocumentOfficeInvocation(commands[0].copy(arguments = mapOf("Color" to DocumentOfficeArgument.IntegerNumber(-1)))) }
        assertThrows(IllegalArgumentException::class.java) { DocumentOfficeInvocation(commands[2].copy(arguments = mapOf("FontHeight.Height" to DocumentOfficeArgument.DoubleNumber(12.25)))) }
        assertThrows(IllegalArgumentException::class.java) { DocumentOfficeInvocation(commands[4].copy(arguments = mapOf("Text" to DocumentOfficeArgument.Text("\uD800")))) }
    }

    @Test fun `clear formatting breaks expanded styles and hyperlinks enforce strict validation`() {
        listOf(".uno:ResetAttributes", ".uno:InsertLinebreak", ".uno:InsertColumnBreak").forEach { name ->
            val command = DocumentOfficeCommand(1, name)
            val request = DocumentOfficeInvocation(command)
            val result = requireNotNull(request.accept(response(request.uri)))
            assertTrue(result.changed)
            assertTrue(result.viewChanged)
            assertEquals("{}", command.toUnoArgumentsJson())
            assertThrows(IllegalArgumentException::class.java) {
                DocumentOfficeInvocation(command.copy(arguments = mapOf("Extra" to DocumentOfficeArgument.Flag(true))))
            }
        }
        DocumentOfficeParagraphStyles.forEach { style ->
            val command = DocumentOfficeCommand(1, ".uno:StyleApply", mapOf(
                "Style" to DocumentOfficeArgument.Text(style),
                "FamilyName" to DocumentOfficeArgument.Text("ParagraphStyles"),
            ))
            DocumentOfficeInvocation(command)
            assertEquals(style, JSONObject(command.toUnoArgumentsJson()).getJSONObject("Style").getString("value"))
        }
        val hyperlink = DocumentOfficeCommand(1, ".uno:SetHyperlink", mapOf(
            "Hyperlink.Text" to DocumentOfficeArgument.Text("Kiyori 文档"),
            "Hyperlink.URL" to DocumentOfficeArgument.Text("https://example.com/path?a=1"),
        ))
        val hyperlinkInvocation = DocumentOfficeInvocation(hyperlink)
        assertTrue(requireNotNull(hyperlinkInvocation.accept(response(hyperlinkInvocation.uri))).changed)
        val json = JSONObject(hyperlink.toUnoArgumentsJson())
        assertEquals("Kiyori 文档", json.getJSONObject("Hyperlink.Text").getString("value"))
        assertEquals("https://example.com/path?a=1", json.getJSONObject("Hyperlink.URL").getString("value"))
        for (bad in listOf(
            mapOf("Hyperlink.Text" to DocumentOfficeArgument.Text(" "), "Hyperlink.URL" to DocumentOfficeArgument.Text("https://example.com")),
            mapOf("Hyperlink.Text" to DocumentOfficeArgument.Text("a\nb"), "Hyperlink.URL" to DocumentOfficeArgument.Text("https://example.com")),
            mapOf("Hyperlink.Text" to DocumentOfficeArgument.Text("ok"), "Hyperlink.URL" to DocumentOfficeArgument.Text("javascript:alert(1)")),
            mapOf("Hyperlink.Text" to DocumentOfficeArgument.Text("ok"), "Hyperlink.URL" to DocumentOfficeArgument.Text("file:///etc/passwd")),
            mapOf("Hyperlink.Text" to DocumentOfficeArgument.Text("ok"), "Hyperlink.URL" to DocumentOfficeArgument.Text("https://user:pass@example.com")),
            mapOf("Hyperlink.Text" to DocumentOfficeArgument.Text("ok")),
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                DocumentOfficeInvocation(DocumentOfficeCommand(1, ".uno:SetHyperlink", bad))
            }
        }
    }
}
