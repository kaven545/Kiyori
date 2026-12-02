package com.kiyori.feature.documents

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DocumentOfficeCommandTest {
    // 仅测试通用 JSON 编码；真实 Writer 命令的参数模式由 InvocationTest 单独约束。
    private fun command(arguments: Map<String, DocumentOfficeArgument>) = DocumentOfficeCommand(1, ".uno:SerializerFixture", arguments)

    @Test fun `UNO arguments retain protocol types and numeric values`() {
        val json = JSONObject(command(mapOf(
            "FontHeight.Height" to DocumentOfficeArgument.FloatNumber(13.5f),
            "Ratio" to DocumentOfficeArgument.DoubleNumber(1.25),
            "Count" to DocumentOfficeArgument.IntegerNumber(Int.MAX_VALUE),
            "Small" to DocumentOfficeArgument.ShortNumber(2),
            "Enabled" to DocumentOfficeArgument.Flag(true),
        )).toUnoArgumentsJson())
        assertEquals("float", json.getJSONObject("FontHeight.Height").getString("type"))
        assertEquals(13.5, json.getJSONObject("FontHeight.Height").getDouble("value"), 0.0)
        assertEquals("any", json.getJSONObject("Ratio").getString("type"))
        val doubleValue = json.getJSONObject("Ratio").getJSONObject("value")
        assertEquals("double", doubleValue.getString("type"))
        assertEquals(1.25, doubleValue.getDouble("value"), 0.0)
        assertEquals("long", json.getJSONObject("Count").getString("type"))
        assertEquals(Int.MAX_VALUE, json.getJSONObject("Count").getInt("value"))
        assertEquals("short", json.getJSONObject("Small").getString("type"))
        assertEquals("boolean", json.getJSONObject("Enabled").getString("type"))
        assertTrue(json.getJSONObject("Enabled").getBoolean("value"))
    }

    @Test fun `user strings cannot escape the typed JSON argument`() {
        val text = "中文\n\"},\"Other\":{\"type\":\"string\",\"value\":\"x\\"
        val json = JSONObject(command(mapOf("SearchItem.SearchString" to DocumentOfficeArgument.Text(text))).toUnoArgumentsJson())
        assertEquals(1, json.length())
        assertEquals(text, json.getJSONObject("SearchItem.SearchString").getString("value"))
        assertEquals("string", json.getJSONObject("SearchItem.SearchString").getString("type"))
    }

    @Test fun `empty argument set is an object`() {
        assertEquals(0, JSONObject(command(emptyMap()).toUnoArgumentsJson()).length())
    }

    @Test fun `non finite values cannot enter protocol`() {
        for (value in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) { DocumentOfficeArgument.DoubleNumber(value) }
        }
        assertThrows(IllegalArgumentException::class.java) { DocumentOfficeArgument.FloatNumber(Float.NaN) }
    }

    @Test fun `UTF8 and escaped output budget is enforced after JSON encoding`() {
        val expanded = command(mapOf("Text" to DocumentOfficeArgument.Text("\u0000".repeat(16384))))
        assertThrows(IllegalArgumentException::class.java) { expanded.toUnoArgumentsJson() }
        val normal = command(mapOf("Text" to DocumentOfficeArgument.Text("文".repeat(16000)))).toUnoArgumentsJson()
        assertTrue(normal.toByteArray(Charsets.UTF_8).size <= 65536)
    }

    @Test fun `malformed names oversized maps and text are rejected`() {
        for (name in listOf(".uno:Bold?macro=1", "Bold", ".uno:", ".uno:Bold\u0000")) {
            assertThrows(IllegalArgumentException::class.java) { command(emptyMap()).copy(name = name).toUnoArgumentsJson() }
        }
        assertThrows(IllegalArgumentException::class.java) {
            command((1..65).associate { "Key$it" to DocumentOfficeArgument.Flag(false) }).toUnoArgumentsJson()
        }
        assertThrows(IllegalArgumentException::class.java) {
            command(mapOf("" to DocumentOfficeArgument.Flag(false))).toUnoArgumentsJson()
        }
        assertThrows(IllegalArgumentException::class.java) {
            command(mapOf("Text" to DocumentOfficeArgument.Text("x".repeat(16385)))).toUnoArgumentsJson()
        }
    }

    @Test fun `Calc unknown print page count does not pretend sheets are pages`() {
        val descriptor = DocumentOfficeDescriptor(DocumentOfficeType.CALC, 3, null, emptySet())
        assertEquals(3, descriptor.partCount)
        assertNull(descriptor.pageCount)
        assertThrows(IllegalArgumentException::class.java) {
            descriptor.copy(pageCount = 0)
        }
    }

    @Test fun `twip extent and pixel dimensions are independent and bounded`() {
        val request = DocumentOfficeTileRequest(1, 0, 0, 1440, 2880, 7680, 7680, 512, 512)
        request.validate()
        assertEquals(1440, request.leftTwips)
        assertEquals(512, request.pixelWidth)
        assertThrows(IllegalArgumentException::class.java) { request.copy(topTwips = Int.MAX_VALUE).validate() }
        assertThrows(IllegalArgumentException::class.java) { request.copy(pixelWidth = 2049).validate() }
        assertThrows(IllegalArgumentException::class.java) { request.copy(renderRevision = -1).validate() }
    }
}
