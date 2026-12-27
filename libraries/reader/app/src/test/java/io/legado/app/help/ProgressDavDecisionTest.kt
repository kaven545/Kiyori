package io.legado.app.help

import io.legado.app.domain.gateway.ProgressReadResult
import io.legado.app.domain.model.ReadingProgress
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class ProgressDavDecisionTest {
    private val good = """{"name":"甲","author":"乙","durChapterIndex":5,"durChapterPos":8,"durChapterTime":1}"""

    @Test
    fun missingFileRequiresReadableParent() = runBlocking {
        var checks = 0
        assertSame(ProgressReadResult.Absent, readProgressFile("甲", "乙", { null }) { checks++; true })
        assertSame(ProgressReadResult.Failed, readProgressFile("甲", "乙", { null }) { checks++; false })
        assertSame(ProgressReadResult.Failed, readProgressFile("甲", "乙", { null }) { checks++; throw IOException() })
        assertEquals(3, checks)
    }

    @Test
    fun acceptsOldOptionalTitleButRejectsIncompleteOrForeignProgress() = runBlocking {
        suspend fun parse(json: String) = readProgressFile("甲", "乙", { json.toByteArray() }) {
            throw AssertionError("Only a missing file can trigger a parent check")
        }
        val expected = ProgressReadResult.Found(ReadingProgress("甲", "乙", 5, 8, 1, null))
        assertEquals(expected, parse(good))
        assertEquals(expected, parse(good.dropLast(1) + ""","durChapterTitle":null}"""))
        listOf(
            "", "{}", "not JSON", good + "[]", good.replace("乙", "丙"),
            good.replace("甲", "丙"), good.replace("5,", "-1,"),
            good.replace("8,", "\"8\","), good.replace("8,", "2147483648,"),
            good.replace("durChapterPos", "unknown"), good.replace("durChapterTime", "durChapterPos"),
        ).forEach { assertSame(ProgressReadResult.Failed, parse(it)) }
    }

    @Test
    fun readInterruptionIsFailureAndCancellationPropagates() {
        runBlocking {
            assertSame(ProgressReadResult.Failed, readProgressFile("甲", "乙", { throw IOException() }) { true })
        }
        assertThrows(CancellationException::class.java) {
            runBlocking { readProgressFile("甲", "乙", { throw CancellationException() }) { true } }
        }
    }
}
