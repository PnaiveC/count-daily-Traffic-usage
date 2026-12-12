package com.example.dailytraffic

import com.example.dailytraffic.time.DayRangeProvider
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WindowTest {
    private var now = 0L
    private val days = DayRangeProvider({ TimeZone.getTimeZone("UTC") }, { now })

    @Test fun rollingWindowCrossesMidnightAndRefreshes() {
        now = days.millisForDate(2026, 0, 1) + 3600000L
        val range = days.recentWindow()
        assertEquals(days.millisForDate(2025, 11, 31) + 22 * 3600000L, range.dayStartMillis)
        assertEquals(now, range.endMillis)
        now += 60000
        assertEquals(range.dayStartMillis + 60000, days.recentWindow().dayStartMillis)
    }

    @Test fun endLimitIncludesFirstDayAndStopsToday() {
        now = days.millisForDate(2026, 1, 1)
        val start = days.addDays(now, -20)
        val limit = days.latestEnd(start)
        assertEquals(15, days.daysInRange(start, limit)?.size)
        assertNull(days.daysInRange(start, days.addDays(limit, 1)))
        assertEquals(now, days.latestEnd(days.addDays(now, -2)))
    }
}
