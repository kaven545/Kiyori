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

    @Test fun `formatAssistantHistoryEntry omits null think tag and preserves real reasoning`() {
        assertEquals(
            "<answer>do(action=\"Tap\", element=[500, 500])</answer>",
            PhoneAgentActionParser.formatAssistantHistoryEntry(null, "do(action=\"Tap\", element=[500, 500])"),
        )
        assertEquals(
            "<answer>finish(message=\"Done\")</answer>",
            PhoneAgentActionParser.formatAssistantHistoryEntry("   ", "finish(message=\"Done\")"),
        )
        assertEquals(
            "<think>checking like button</think><answer>finish(message=\"Liked\")</answer>",
            PhoneAgentActionParser.formatAssistantHistoryEntry("checking like button", "finish(message=\"Liked\")"),
        )
    }

    @Test fun `parseThinkingAndAction handles standard tags, same-line closing think, code fences, and rejects unclosed prose`() {
        val standard = PhoneAgentActionParser.parseThinkingAndAction(
            "<think>Locate like button</think><answer>do(action=\"Tap\", element=[120, 480])</answer>",
        )
        assertEquals("Locate like button", standard.first)
        assertEquals("do", PhoneAgentActionParser.parse(standard.second).metadata)

        val sameLine = PhoneAgentActionParser.parseThinkingAndAction(
            "<think>Already liked</think>finish(message=\"Video is already liked\")",
        )
        assertEquals("Already liked", sameLine.first)
        assertEquals("finish", PhoneAgentActionParser.parse(sameLine.second).metadata)

        val fenced = PhoneAgentActionParser.parseThinkingAndAction(
            "<think>Scroll down</think>\n```text\ndo(action=\"Swipe\", start=[500, 800], end=[500, 200])\n```",
        )
        assertEquals("Swipe", PhoneAgentActionParser.parse(fenced.second).actionName)

        val unclosedProse = PhoneAgentActionParser.parseThinkingAndAction(
            "<think>当前视频已经点赞了，不需要再次点击",
        )
        assertEquals("unknown", PhoneAgentActionParser.parse(unclosedProse.second).metadata)
    }
}
