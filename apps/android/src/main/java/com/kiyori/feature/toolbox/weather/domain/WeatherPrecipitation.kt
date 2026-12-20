package com.kiyori.feature.toolbox.weather.domain

import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalQueries

/** 分钟降水图横轴是两个实际采样时刻之间的时间，缺测不挤占相邻柱的位置。 */
internal object WeatherPrecipitation {
    data class Sample(val point: MinutelyPoint, val position: Float)
    data class Chart(
        val samples: List<Sample>,
        val start: String,
        val end: String,
        val peak: MinutelyPoint,
        val spanMinutes: Long,
    ) {
        val peakLabel: String
            get() = "峰值 ${WeatherUnits.extractHourMinute(peak.timeIso)} · ${peak.precipMmPerHour} mm/h"

        val description: String
            get() = "分钟降水，$start 至 $end，共 $spanMinutes 分钟，${samples.size} 个预报点，$peakLabel"
    }

    private data class TimedPoint(
        val point: MinutelyPoint,
        val local: LocalDateTime,
        val offset: ZoneOffset?,
    )

    private fun timed(points: List<MinutelyPoint>): List<Pair<Long, MinutelyPoint>> {
        val entries = points.mapNotNull { point ->
            if (!point.precipMmPerHour.isFinite() || point.precipMmPerHour < 0.0) return@mapNotNull null
            try {
                val instant = DateTimeFormatter.ISO_DATE_TIME.parse(point.timeIso)
                TimedPoint(point, LocalDateTime.from(instant), instant.query(TemporalQueries.offset()))
            } catch (_: DateTimeException) {
                null
            }
        }
        // 无偏移的城市本地时间不能按设备时区解释。仅当整组都明确给出偏移时换算为绝对时间。
        val hasOffsets = entries.all { it.offset != null }
        val byTime = sortedMapOf<Long, MinutelyPoint>()
        for (entry in entries) {
            val offset = if (hasOffsets) requireNotNull(entry.offset) else ZoneOffset.UTC
            val second = entry.local.toEpochSecond(offset)
            val previous = byTime[second]
            // 同一时刻重复上报不重复画柱，也不让零值抹掉已报告的降水。
            if (previous == null || previous.precipMmPerHour < entry.point.precipMmPerHour) {
                byTime[second] = entry.point
            }
        }
        return byTime.toList()
    }

    fun forecast(
        summary: String?,
        points: List<MinutelyPoint>,
        updatedTimeIso: String?,
    ): MinutelyPrecipitation? {
        val valid = timed(points).map { it.second }
        val text = summary?.trim().orEmpty()
        if (text.isEmpty() && valid.isEmpty()) return null
        val label = text.ifEmpty {
            if (valid.any { it.precipMmPerHour > 0.0 }) "部分预报时段有降水" else "已有预报时段未显示降水"
        }
        return MinutelyPrecipitation(label, valid, updatedTimeIso)
    }

    fun chart(points: List<MinutelyPoint>): Chart? {
        val entries = timed(points)
        if (entries.isEmpty()) return null
        val first = entries.first().first
        val span = entries.last().first - first
        val samples = entries.map { (time, point) ->
            Sample(point, if (span == 0L) 0.5f else (time - first).toFloat() / span)
        }
        return Chart(
            samples = samples,
            start = WeatherUnits.extractHourMinute(samples.first().point.timeIso),
            end = WeatherUnits.extractHourMinute(samples.last().point.timeIso),
            peak = samples.maxBy { it.point.precipMmPerHour }.point,
            spanMinutes = span / 60,
        )
    }
}
