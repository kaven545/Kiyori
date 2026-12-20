package com.kiyori.feature.toolbox.weather.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/** 各源返回城市当地时间。按当地日历对齐，不用设备时区或列表下标推测“今天”。 */
internal object WeatherTimeline {
    private inline fun <T> parse(block: () -> T): T? = try {
        block()
    } catch (_: DateTimeParseException) {
        null
    }

    fun localTime(value: String?): LocalTime? {
        if (value.isNullOrBlank()) return null
        return parse {
            if ('T' in value) LocalDateTime.parse(value, DateTimeFormatter.ISO_DATE_TIME).toLocalTime()
            else LocalTime.parse(value, DateTimeFormatter.ISO_TIME)
        }
    }

    fun date(value: String?): LocalDate? {
        if (value.isNullOrBlank()) return null
        return parse {
            if ('T' in value) LocalDateTime.parse(value, DateTimeFormatter.ISO_DATE_TIME).toLocalDate()
            else LocalDate.parse(value)
        }
    }

    fun hour(value: String?): LocalDateTime? {
        if (value.isNullOrBlank()) return null
        return parse { LocalDateTime.parse(value, DateTimeFormatter.ISO_DATE_TIME).truncatedTo(ChronoUnit.HOURS) }
    }

    fun sameHour(first: String?, second: String?): Boolean {
        val a = hour(first) ?: return false
        if (a != hour(second)) return false
        // 夏令时结束时同一个当地小时可能出现两次。两边都声明偏移时也要比较偏移。
        val firstOffset = parse { java.time.OffsetDateTime.parse(first).offset }
        val secondOffset = parse { java.time.OffsetDateTime.parse(second).offset }
        return firstOffset == null || secondOffset == null || firstOffset == secondOffset
    }

    fun dayOffset(forecastDate: String, observedTime: String?): Int? {
        val reference = date(observedTime) ?: return null
        val day = date(forecastDate) ?: return null
        return ChronoUnit.DAYS.between(reference, day).toInt()
    }
}
