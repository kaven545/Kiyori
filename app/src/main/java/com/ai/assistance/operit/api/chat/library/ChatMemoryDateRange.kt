package com.ai.assistance.operit.api.chat.library

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** 日期选择器以 UTC 午夜编码日历日期；实际过滤按用户选择时的时区计算半开区间。 */
data class ChatMemoryDateRange(val startInclusive: Long, val endExclusive: Long) {
    init { require(endExclusive > startInclusive) { "Memory range must not be empty or reversed" } }
    operator fun contains(timestamp: Long): Boolean = timestamp >= startInclusive && timestamp < endExclusive

    companion object {
        fun fromDates(start: LocalDate, end: LocalDate, zone: ZoneId): ChatMemoryDateRange {
            require(!end.isBefore(start)) { "Memory end date precedes start date" }
            return ChatMemoryDateRange(start.atStartOfDay(zone).toInstant().toEpochMilli(),
                end.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
        }

        fun pickerDate(value: Long): LocalDate = Instant.ofEpochMilli(value).atZone(ZoneOffset.UTC).toLocalDate()
    }
}
