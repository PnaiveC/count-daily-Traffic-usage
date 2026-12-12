package com.example.dailytraffic.data

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import com.example.dailytraffic.domain.TrafficBytes
import com.example.dailytraffic.domain.NetworkFilter
import com.example.dailytraffic.time.DayRange

data class Period(val start: Long, val end: Long, val bytes: TrafficBytes)
data class HistorySection(val network: NetworkFilter, val periods: List<Period>?)

internal fun mergePeriods(raw: List<Period>, range: DayRange): List<Period> {
    val sums = mutableMapOf<Pair<Long, Long>, TrafficBytes>()
    for (period in raw) {
        if (period.start < range.dayStartMillis || period.end > range.endMillis ||
            period.end <= period.start) continue
        val key = period.start to period.end
        sums[key] = (sums[key] ?: TrafficBytes.ZERO) + period.bytes
    }
    return sums.map { (key, bytes) -> Period(key.first, key.second, bytes) }
        .sortedWith(compareBy({ it.start }, { it.end }))
}

interface NetworkStatsDataSource {
    fun history(networkType: Int, range: DayRange, uid: Int?): List<Period>
    fun queryDevice(networkType: Int, range: DayRange): TrafficBytes
    fun queryUid(networkType: Int, range: DayRange): Map<Int, TrafficBytes>
}

class AndroidNetworkStatsDataSource(context: Context) : NetworkStatsDataSource {
    private val manager =
        context.applicationContext.getSystemService(NetworkStatsManager::class.java)
            ?: error("NetworkStatsManager unavailable")

    override fun history(networkType: Int, range: DayRange, uid: Int?): List<Period> {
        val stats = (if (uid == null) {
            manager.queryDetails(networkType, null, range.dayStartMillis, range.endMillis)
        } else {
            manager.queryDetailsForUid(networkType, null, range.dayStartMillis, range.endMillis, uid)
        }) ?: error("History unavailable")
        val periods = mutableListOf<Period>()
        try {
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                if (!stats.getNextBucket(bucket)) error("Incomplete history")
                if (uid != null && bucket.uid != uid) continue
                if (bucket.uid == NetworkStats.Bucket.UID_ALL) continue
                periods += Period(bucket.startTimeStamp, bucket.endTimeStamp,
                    TrafficBytes(bucket.rxBytes.coerceAtLeast(0), bucket.txBytes.coerceAtLeast(0)))
            }
        } finally {
            stats.close()
        }
        return periods
    }

    override fun queryDevice(networkType: Int, range: DayRange): TrafficBytes {
        val bucket = manager.querySummaryForDevice(
            networkType,
            null,
            range.dayStartMillis,
            range.endMillis
        ) ?: error("Device traffic query unavailable")
        return TrafficBytes(
            rx = bucket.rxBytes.coerceAtLeast(0L),
            tx = bucket.txBytes.coerceAtLeast(0L)
        )
    }

    override fun queryUid(networkType: Int, range: DayRange): Map<Int, TrafficBytes> {
        val stats = manager.querySummary(
            networkType,
            null,
            range.dayStartMillis,
            range.endMillis
        ) ?: error("UID traffic query unavailable")

        val totals = HashMap<Int, TrafficBytes>()
        try {
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                if (!stats.getNextBucket(bucket)) break
                val uid = bucket.uid
                val current = totals[uid] ?: TrafficBytes.ZERO
                totals[uid] = current + TrafficBytes(
                    rx = bucket.rxBytes.coerceAtLeast(0L),
                    tx = bucket.txBytes.coerceAtLeast(0L)
                )
            }
        } finally {
            stats.close()
        }
        return totals
    }

}
