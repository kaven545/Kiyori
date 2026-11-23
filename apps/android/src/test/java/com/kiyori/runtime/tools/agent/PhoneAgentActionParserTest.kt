package com.kiyori.runtime.tools.agent

import org.junit.Assert.*
import org.junit.Test

class PhoneAgentActionParserTest {
    @Test fun `embedded actions delimiters escapes and Unicode stay in the typed text`() {
        val action = PhoneAgentActionParser.parse("""do(action="SetNodeText", node="snapshot/7", text="写入 \"hello\", finish(message='x')\n😀")""")
        assertEquals("do", action.metadata)
        assertEquals("SetNodeText", action.actionName)
        assertEquals("写入 \"hello\", finish(message='x')\n😀", action.fields["text"])
    }

    @Test fun `coordinates single quoted text and finish preserve the existing action syntax`() {
        assertEquals("100, 999", PhoneAgentActionParser.parse("do(action='Tap', element=[100, 999])").fields["element"])
        assertEquals("finish", PhoneAgentActionParser.parse("finish(message=\"Done\")").metadata)
        assertEquals("", PhoneAgentActionParser.parse("do(action='Type', text='')").fields["text"])
    }

    @Test fun `truncated duplicate or concatenated commands never choose a partial action`() {
        listOf("do(action='Tap', element=[1,2]", "do(action='Tap', action='Home')",
            "do(action='Type', text='unfinished)", "do(action='Tap') do(action='Home')",
            "finish(message='Done') trailing text", "do(action='Home',)").forEach {
            assertEquals(it, "unknown", PhoneAgentActionParser.parse(it).metadata)
        }
    }
}
