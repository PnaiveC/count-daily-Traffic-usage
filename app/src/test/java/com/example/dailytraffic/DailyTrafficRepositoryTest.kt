package com.example.dailytraffic

import android.net.ConnectivityManager
import com.example.dailytraffic.data.Period
import com.example.dailytraffic.data.mergePeriods
import com.example.dailytraffic.domain.NetworkFilter
import com.example.dailytraffic.data.DailyTrafficRepository
import com.example.dailytraffic.data.NetworkStatsDataSource
import com.example.dailytraffic.data.ResolvedUid
import com.example.dailytraffic.data.UidPackageResolver
import com.example.dailytraffic.domain.LoadState
import com.example.dailytraffic.domain.TrafficBytes
import com.example.dailytraffic.time.DayRange
import com.example.dailytraffic.time.DayRangeProvider
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("DEPRECATION")
class DailyTrafficRepositoryTest {
    private val zone = TimeZone.getTimeZone("Asia/Shanghai")
    private val now = millis(2026, Calendar.NOVEMBER, 14, 12, 0, 0)
    private val day13 = millis(2026, Calendar.NOVEMBER, 13, 0, 0, 0)
    private val day14 = millis(2026, Calendar.NOVEMBER, 14, 0, 0, 0)
    private val provider = DayRangeProvider(
        timeZoneProvider = { zone },
        nowProvider = { now }
    )

    @Test
    fun rangeKeepsFailedDayUnavailableAndContinues() {
        val stats = FakeStats(
            device = mapOf(
                day13 to Pair(TrafficBytes(10, 0), TrafficBytes(20, 0)),
                day14 to Pair(TrafficBytes(30, 0), TrafficBytes(40, 0))
            ),
            uidBytes = mapOf(
                day13 to TrafficBytes(5, 0),
                day14 to TrafficBytes(7, 0)
            ),
            failures = setOf(day13)
        )
        val progress = ArrayList<Pair<Int, Int>>()
        val repository = repository(stats)

        val result = repository.loadRange(day13, day14) { loaded, total ->
            progress += Pair(loaded, total)
        } as LoadState.Success

        assertEquals(listOf(Pair(1, 2), Pair(2, 2)), progress)
        assertFalse(result.value.complete)
        assertNull(result.value.days.first().uidBytes(100, NetworkFilter.ALL))
        assertEquals(TrafficBytes(7, 0), result.value.days.last().uidBytes(100, NetworkFilter.ALL))
        assertEquals(TrafficBytes.ZERO, result.value.days.last().uidBytes(100, NetworkFilter.WIFI))
        assertEquals(TrafficBytes.ZERO, result.value.days.last().uidBytes(200, NetworkFilter.ALL))
        assertNull(result.value.days[0].mobileBytes)
        assertNull(result.value.days[0].bytesFor(com.example.dailytraffic.domain.NetworkFilter.ALL))
        assertEquals(TrafficBytes(30, 0), result.value.days[1].mobileBytes)
        assertNull(result.value.deviceMobile)
        assertEquals(7L, result.value.appRows.single().mobileBytes.total)
    }

    @Test
    fun rangeAggregatesSuccessfulDaysAndDeviceTotal() {
        val stats = FakeStats(
            device = mapOf(
                day13 to Pair(TrafficBytes(10, 1), TrafficBytes(20, 2)),
                day14 to Pair(TrafficBytes(30, 3), TrafficBytes(40, 4))
            ),
            uidBytes = mapOf(
                day13 to TrafficBytes(5, 1),
                day14 to TrafficBytes(7, 2)
            )
        )
        val repository = repository(stats)

        val result = repository.loadRange(day13, day14) { _, _ -> } as LoadState.Success

        assertTrue(result.value.complete)
        assertEquals(TrafficBytes(40, 4), result.value.deviceMobile)
        assertEquals(TrafficBytes(60, 6), result.value.deviceWifi)
        assertEquals(15L, result.value.appRows.single().mobileBytes.total)
    }

    @Test fun historyKeepsDifferentBoundariesAndRejectsPartialBuckets() {
        val a = Period(10, 20, TrafficBytes(1, 2))
        val b = a.copy(end = 25)
        assertEquals(listOf(a.copy(bytes = TrafficBytes(2, 4)), b),
            mergePeriods(listOf(b, a, a, a.copy(start = 9), b.copy(end = 26), a.copy(end = 10)),
                DayRange(10, 25)))
    }

    @Test fun missingWifiDoesNotDiscardMobileHistory() {
        val result = repository(FakeStats(emptyMap(), emptyMap()))
            .history(DayRange(day13, day14), -5, NetworkFilter.ALL)
        assertEquals(TrafficBytes(1, 2), result.first().periods?.single()?.bytes)
        assertNull(result.last().periods)
    }

    private fun repository(stats: FakeStats) = DailyTrafficRepository(
        stats,
        object : UidPackageResolver {
            override fun resolve(uid: Int) = ResolvedUid(
                label = "App $uid",
                packageNames = listOf("app$uid"),
                icon = null,
                isSharedUid = false,
                openPackage = "app$uid"
            )
        },
        provider
    )

    private class FakeStats(
        private val device: Map<Long, Pair<TrafficBytes, TrafficBytes>>,
        private val uidBytes: Map<Long, TrafficBytes>,
        private val failures: Set<Long> = emptySet()
    ) : NetworkStatsDataSource {
        override fun history(networkType: Int, range: DayRange, uid: Int?): List<Period> {
            if (networkType == ConnectivityManager.TYPE_WIFI) error("Unavailable")
            return listOf(Period(range.dayStartMillis, range.endMillis, TrafficBytes(1, 2)))
        }

        override fun queryDevice(networkType: Int, range: DayRange): TrafficBytes {
            check(range.dayStartMillis !in failures) { "query failed" }
            val values = device.getValue(range.dayStartMillis)
            return if (networkType == ConnectivityManager.TYPE_MOBILE) values.first else values.second
        }

        override fun queryUid(
            networkType: Int,
            range: DayRange
        ): Map<Int, TrafficBytes> {
            val bytes = uidBytes[range.dayStartMillis] ?: TrafficBytes.ZERO
            return if (networkType == ConnectivityManager.TYPE_MOBILE) {
                mapOf(100 to bytes)
            } else {
                emptyMap()
            }
        }
    }

    private fun millis(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int
    ): Long = Calendar.getInstance(zone).apply {
        clear()
        set(year, month, day, hour, minute, second)
    }.timeInMillis
}
