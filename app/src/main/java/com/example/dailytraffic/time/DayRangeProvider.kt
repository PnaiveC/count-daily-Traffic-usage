package com.example.dailytraffic.time

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class DayRange(
    val dayStartMillis: Long,
    val endMillis: Long
)

class DayRangeProvider(
    private val timeZoneProvider: () -> TimeZone = { TimeZone.getDefault() },
    private val nowProvider: () -> Long = { System.currentTimeMillis() }
) {
    fun now(): Long = nowProvider()

    fun recentWindow(): DayRange {
        val end = now()
        return DayRange(end - 3 * 60 * 60 * 1000L, end)
    }

    fun formatWindow(window: DayRange): String {
        val sameDay = startOfDay(window.dayStartMillis) == startOfDay(window.endMillis)
        val format = SimpleDateFormat(if (sameDay) "HH:mm" else "MM-dd HH:mm", Locale.getDefault())
        format.timeZone = timeZoneProvider()
        return "${format.format(Date(window.dayStartMillis))} – ${format.format(Date(window.endMillis))}"
    }

    fun latestEnd(start: Long): Long = minOf(addDays(start, MAX_RANGE_DAYS - 1), startOfDay(now()))

    fun startOfDay(millis: Long): Long = calendar(millis).apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun addDays(dayStartMillis: Long, days: Int): Long =
        calendar(dayStartMillis).apply {
            add(Calendar.DAY_OF_MONTH, days)
        }.timeInMillis

    fun isToday(dayStartMillis: Long, nowMillis: Long = nowProvider()): Boolean =
        startOfDay(dayStartMillis) == startOfDay(nowMillis)

    fun rangeFor(dayStartMillis: Long, nowMillis: Long = nowProvider()): DayRange? {
        val start = startOfDay(dayStartMillis)
        val todayStart = startOfDay(nowMillis)
        if (start > todayStart) return null

        val end = if (start == todayStart) {
            maxOf(nowMillis, start + 1L)
        } else {
            addDays(start, 1)
        }
        return DayRange(dayStartMillis = start, endMillis = end)
    }

    fun daysInRange(
        startDayStartMillis: Long,
        endDayStartMillis: Long,
        maxDays: Int = MAX_RANGE_DAYS,
        nowMillis: Long = nowProvider()
    ): List<Long>? {
        val start = startOfDay(startDayStartMillis)
        val end = startOfDay(endDayStartMillis)
        if (start > end || end > startOfDay(nowMillis) || maxDays <= 0) return null

        val days = ArrayList<Long>(maxDays)
        var day = start
        while (day <= end) {
            if (days.size == maxDays) return null
            days += day
            day = addDays(day, 1)
        }
        return days
    }

    fun calendarFor(dayStartMillis: Long): Calendar = calendar(dayStartMillis)

    fun millisForDate(year: Int, month: Int, dayOfMonth: Int): Long =
        calendar(0L).apply {
            clear()
            set(year, month, dayOfMonth)
        }.timeInMillis

    fun formatDay(dayStartMillis: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).apply {
            timeZone = timeZoneProvider()
        }.format(Date(dayStartMillis))

    fun formatRange(startDayStartMillis: Long, endDayStartMillis: Long): String {
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).apply {
            timeZone = timeZoneProvider()
        }
        return "${format.format(Date(startDayStartMillis))} → ${format.format(Date(endDayStartMillis))}"
    }

    private fun calendar(millis: Long): Calendar =
        Calendar.getInstance(timeZoneProvider()).apply {
            timeInMillis = millis
        }

    companion object {
        const val MAX_RANGE_DAYS = 15
    }
}
