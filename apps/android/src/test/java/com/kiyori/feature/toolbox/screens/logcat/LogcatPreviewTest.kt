package com.kiyori.feature.toolbox.screens.logcat

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class LogcatPreviewTest {
    @Test fun `UTF8 tail drops only the incomplete first line and keeps complete final lines`() {
        val file = File.createTempFile("kiyori-log-tail-test", ".txt")
        try {
            file.writeText("很长的旧日志内容\n完整的第一行\n完整的第二行\n", Charsets.UTF_8)
            val tailSize = "容\n完整的第一行\n完整的第二行\n".toByteArray(Charsets.UTF_8).size - 1
            assertEquals(listOf("完整的第一行", "完整的第二行"), readLogTail(file, tailSize, 500))
            assertEquals(listOf("完整的第二行"), readLogTail(file, tailSize, 1))
            assertFalse(readLogTail(file, tailSize).joinToString().contains('\uFFFD'))
            val exactBoundarySize = "完整的第一行\n完整的第二行\n".toByteArray(Charsets.UTF_8).size
            assertEquals(listOf("完整的第一行", "完整的第二行"), readLogTail(file, exactBoundarySize))
        } finally { file.delete() }
    }

    @Test fun `empty files and a single oversized line remain bounded without altering the log`() {
        val file = File.createTempFile("kiyori-log-tail-test", ".txt")
        try {
            assertTrue(readLogTail(file).isEmpty())
            val source = "x".repeat(1024)
            file.writeText(source)
            assertTrue(readLogTail(file, 64).isEmpty())
            assertEquals(source, file.readText())
        } finally { file.delete() }
    }
}
