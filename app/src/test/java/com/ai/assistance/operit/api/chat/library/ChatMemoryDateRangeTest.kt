package com.ai.assistance.operit.api.chat.library

import com.ai.assistance.operit.data.model.ChatMessage
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class ChatMemoryDateRangeTest {
    @Test fun inclusiveDatesUseLocalMidnightsAndRespectDst() {
        val date = LocalDate.of(2026, 3, 8)
        val range = ChatMemoryDateRange.fromDates(date, date, ZoneId.of("America/New_York"))
        assertEquals(23 * 60 * 60 * 1000L, range.endExclusive - range.startInclusive)
        assertTrue(range.startInclusive in range)
        assertTrue(range.endExclusive - 1 in range)
        assertFalse(range.endExclusive in range)
        assertFalse(range.startInclusive - 1 in range)
        assertEquals(date, ChatMemoryDateRange.pickerDate(date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()))
    }

    @Test fun plannerNeverPullsSourceOutsideTheSelectedInterval() {
        val range = ChatMemoryDateRange(100, 200)
        val input = listOf(
            ChatMessage(sender = "user", content = "outside", timestamp = 99),
            ChatMessage(sender = "ai", content = "orphan", timestamp = 100),
            ChatMessage(sender = "user", content = "inside", timestamp = 110),
            ChatMessage(sender = "ai", content = "answer", timestamp = 199),
            ChatMessage(sender = "user", content = "next day", timestamp = 200),
        )
        val windows = ChatMemoryWindowPlanner.plan(input, 8, range)
        assertEquals(listOf("inside", "answer"), windows.flatMap { it.messages }.map { it.content })
        assertEquals(2, windows.sumOf { it.sourceMessageCount })
    }

    @Test fun reversedRangesAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { ChatMemoryDateRange(2, 1) }
    }
}
