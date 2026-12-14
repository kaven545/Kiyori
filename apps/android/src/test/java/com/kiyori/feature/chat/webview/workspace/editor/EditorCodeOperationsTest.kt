package com.kiyori.feature.chat.webview.workspace.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EditorCodeOperationsTest {
    @Test
    fun matchesNestedBracketsAtOrBeforeCursor() {
        val code = "fun demo(a: List<Int>) { return (a[0]) }"
        val parenOpen = code.indexOf('(')
        val parenClose = code.indexOf(')')
        assertEquals(parenOpen to parenClose, EditorCodeOperations.findMatchingBracket(code, parenOpen))
        assertEquals(parenOpen to parenClose, EditorCodeOperations.findMatchingBracket(code, parenClose + 1))

        val angleOpen = code.indexOf('<')
        val angleClose = code.indexOf('>')
        assertEquals(angleOpen to angleClose, EditorCodeOperations.findMatchingBracket(code, angleOpen))

        assertNull(EditorCodeOperations.findMatchingBracket("unclosed (", 9))
    }

    @Test
    fun findsAndReplacesLiteralRegexAndWholeWordMatches() {
        val src = "val foo = 1\nval foobar = 2\nval FOO = 3"
        val whole = EditorCodeOperations.findAllMatches(src, "foo", ignoreCase = true, wholeWord = true)
        assertEquals(2, whole.size)

        val (replaced, count) = EditorCodeOperations.replaceAllMatches(
            text = src,
            query = "foo",
            replacement = "baz",
            ignoreCase = false,
            wholeWord = true,
        )
        assertEquals(1, count)
        assertEquals("val baz = 1\nval foobar = 2\nval FOO = 3", replaced)
    }

    @Test
    fun executesMtLineOperationsCleanly() {
        val src = "alpha\nbeta\ngamma"
        val betaOffset = src.indexOf("beta")
        assertEquals("beta", EditorCodeOperations.copyCurrentLine(src, betaOffset, betaOffset))

        val dup = EditorCodeOperations.duplicateCurrentLine(src, betaOffset, betaOffset)
        assertEquals("alpha\nbeta\nbeta\ngamma", dup.text)

        val del = EditorCodeOperations.deleteCurrentLine(src, betaOffset, betaOffset)
        assertEquals("alpha\ngamma", del.text)

        val movedUp = EditorCodeOperations.moveLine(src, betaOffset, betaOffset, up = true)
        assertEquals("beta\nalpha\ngamma", movedUp.text)

        val movedDown = EditorCodeOperations.moveLine(src, betaOffset, betaOffset, up = false)
        assertEquals("alpha\ngamma\nbeta", movedDown.text)

        val cleared = EditorCodeOperations.clearCurrentLine(src, betaOffset, betaOffset)
        assertEquals("alpha\n\ngamma", cleared.text)
    }

    @Test
    fun togglesCommentsIndentCaseFormatAndMinify() {
        val kt = "val a = 1\nval b = 2"
        val commented = EditorCodeOperations.toggleLineComment(kt, 0, kt.length, "kotlin")
        assertEquals("// val a = 1\n// val b = 2", commented.text)
        val uncommented = EditorCodeOperations.toggleLineComment(commented.text, 0, commented.text.length, "kotlin")
        assertEquals(kt, uncommented.text)

        val html = "<div>hi</div>"
        val htmlCommented = EditorCodeOperations.toggleLineComment(html, 0, html.length, "html")
        assertEquals("<!-- <div>hi</div> -->", htmlCommented.text)
        assertEquals(html, EditorCodeOperations.toggleLineComment(htmlCommented.text, 0, htmlCommented.text.length, "html").text)

        val indented = EditorCodeOperations.adjustIndent(kt, 0, kt.length, increase = true, indentUnit = "  ")
        assertEquals("  val a = 1\n  val b = 2", indented.text)
        assertEquals(kt, EditorCodeOperations.adjustIndent(indented.text, 0, indented.text.length, increase = false, indentUnit = "  ").text)

        val upper = EditorCodeOperations.transformCase("hello", 0, 5, uppercase = true)
        assertEquals("HELLO", upper.text)

        val prettyJson = EditorCodeOperations.formatCode("""{"a":1,"b":[2,3]}""", "json")
        assertEquals("{\n  \"a\": 1,\n  \"b\": [\n    2,\n    3\n  ]\n}", prettyJson)
        assertEquals("""{"a":1,"b":[2,3]}""", EditorCodeOperations.minifyCode(prettyJson, "json"))
    }
}
