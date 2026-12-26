package com.kiyori.data.repository

import org.junit.Assert.*
import org.junit.Test

class LocatorTextTest {
    @Test fun visibilityPrecedesWindowing() {
        val raw = "<think>" + "hidden ".repeat(6000) + "</think><tool_result>secret</tool_result>最终回答"
        assertEquals("最终回答", locatorText("ai", raw, ""))
        assertNull(locatorText("ai", raw, "secret"))
        assertNull(locatorText("ai", raw, "hidden"))
        assertNull(locatorText("ai", "前文<think>未完成", "未完成"))
        assertNull(locatorText("think", "不可见", "不可见"))
        assertTrue(locatorText("ai", "a".repeat(200) + "Kiyori", "kiyori")!!.contains("Kiyori"))
    }

    @Test fun attachmentShowsNameButNotBody() {
        val text = """<attachment id="1" filename="/dir/hello.jpg" type="image">secret</attachment>"""
        assertEquals("附件 · hello.jpg", locatorText("user", text, ""))
        assertNull(locatorText("user", text, "secret"))
    }
}
