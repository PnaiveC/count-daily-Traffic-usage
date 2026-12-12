package com.example.dailytraffic.data

import android.net.ConnectivityManager
import android.os.RemoteException
import com.example.dailytraffic.domain.DailyTraffic
import com.example.dailytraffic.domain.DailyUsagePoint
import com.example.dailytraffic.domain.ErrorKind
import com.example.dailytraffic.domain.LoadState
import com.example.dailytraffic.domain.NetworkFilter
import com.example.dailytraffic.domain.RangeDayUsage
import com.example.dailytraffic.domain.RangeTraffic
import com.example.dailytraffic.domain.SharedUidGroup
import com.example.dailytraffic.domain.TrafficAggregator
import com.example.dailytraffic.domain.TrafficBytes
import com.example.dailytraffic.domain.TrafficRow
import com.example.dailytraffic.domain.UidUsage
import com.example.dailytraffic.domain.WeeklyUsage
import com.example.dailytraffic.domain.trafficBytesFor
import com.example.dailytraffic.time.DayRange
import com.example.dailytraffic.time.DayRangeProvider

@Suppress("DEPRECATION")
class DailyTrafficRepository(
    private val stats: NetworkStatsDataSource,
    private val packages: UidPackageResolver,
    private val dayRangeProvider: DayRangeProvider
) {
    fun load(range: DayRange): LoadState<DailyTraffic> =
        queryState {
            dailyTraffic(queryDaySnapshot(range))
        }

    fun history(range: DayRange, uid: Int?, filter: NetworkFilter): List<HistorySection> =
        listOf(NetworkFilter.MOBILE, NetworkFilter.WIFI)
            .filter { filter == NetworkFilter.ALL || filter == it }
            .map { network ->
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                val type = if (network == NetworkFilter.MOBILE) ConnectivityManager.TYPE_MOBILE
                    else ConnectivityManager.TYPE_WIFI
                val periods = try {
                    mergePeriods(stats.history(type, range, uid), range)
                } catch (e: InterruptedException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                HistorySection(network, periods)
            }

    fun loadWeekly(
        uid: Int,
        endDayStartMillis: Long,
        filter: NetworkFilter
    ): LoadState<WeeklyUsage> {
        val points = ArrayList<DailyUsagePoint>(7)
        for (offset in 6 downTo 0) {
            val dayStart = dayRangeProvider.addDays(endDayStartMillis, -offset)
            val range = dayRangeProvider.rangeFor(dayStart)
            if (range == null) {
                points += DailyUsagePoint(dayStart, null)
                continue
            }

            val bytes = try {
                queryUid(range, uid, filter)
            } catch (_: SecurityException) {
                return LoadState.PermissionDenied
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return LoadState.Failure(ErrorKind.UNKNOWN)
            } catch (_: Exception) {
                null
            }
            points += DailyUsagePoint(dayStart, bytes)
        }
        return LoadState.Success(
            WeeklyUsage(
                uid = uid,
                endDayStartMillis = endDayStartMillis,
                filter = filter,
                points = points
            )
        )
    }

    fun loadRange(
        startDayStartMillis: Long,
        endDayStartMillis: Long,
        onProgress: (loadedDays: Int, totalDays: Int) -> Unit
    ): LoadState<RangeTraffic> {
        val dayStarts = dayRangeProvider.daysInRange(
            startDayStartMillis,
            endDayStartMillis
        ) ?: return LoadState.Failure(ErrorKind.INVALID_RANGE)

        val days = ArrayList<RangeDayUsage>(dayStarts.size)
        val uidTotals = LinkedHashMap<Int, UidUsage>()
        var deviceMobile = TrafficBytes.ZERO
        var deviceWifi = TrafficBytes.ZERO
        var completedDays = 0

        for ((index, dayStart) in dayStarts.withIndex()) {
            val range = dayRangeProvider.rangeFor(dayStart)
            val snapshot = if (range == null) {
                null
            } else {
                try {
                    queryDaySnapshot(range)
                } catch (_: SecurityException) {
                    return LoadState.PermissionDenied
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return LoadState.Failure(ErrorKind.UNKNOWN)
                } catch (_: Exception) {
                    null
                }
            }

            if (snapshot == null) {
                days += RangeDayUsage(dayStart, null, null)
            } else {
                completedDays++
                val byUid = TrafficAggregator.merge(snapshot.mobileUids, snapshot.wifiUids)
                days += RangeDayUsage(
                    dayStartMillis = dayStart,
                    mobileBytes = snapshot.deviceMobile,
                    wifiBytes = snapshot.deviceWifi,
                    byUid = byUid
                )
                deviceMobile += snapshot.deviceMobile
                deviceWifi += snapshot.deviceWifi
                for ((uid, usage) in byUid) {
                    val current = uidTotals[uid]
                        ?: UidUsage(TrafficBytes.ZERO, TrafficBytes.ZERO)
                    uidTotals[uid] = current + usage
                }
            }
            onProgress(index + 1, dayStarts.size)
        }

        val complete = completedDays == dayStarts.size
        val content = resolveTraffic(uidTotals)
        return LoadState.Success(
            RangeTraffic(
                startDayStartMillis = dayStarts.first(),
                endDayStartMillis = dayStarts.last(),
                deviceMobile = if (complete) deviceMobile else null,
                deviceWifi = if (complete) deviceWifi else null,
                days = days,
                appRows = content.first,
                sharedGroups = content.second
            )
        )
    }

    private fun queryDaySnapshot(range: DayRange): DaySnapshot =
        DaySnapshot(
            range = range,
            deviceMobile = stats.queryDevice(ConnectivityManager.TYPE_MOBILE, range),
            deviceWifi = stats.queryDevice(ConnectivityManager.TYPE_WIFI, range),
            mobileUids = stats.queryUid(ConnectivityManager.TYPE_MOBILE, range),
            wifiUids = stats.queryUid(ConnectivityManager.TYPE_WIFI, range)
        )

    private fun queryUid(
        range: DayRange,
        uid: Int,
        filter: NetworkFilter
    ): TrafficBytes {
        val mobile = if (filter != NetworkFilter.WIFI) {
            stats.queryUid(ConnectivityManager.TYPE_MOBILE, range)[uid] ?: TrafficBytes.ZERO
        } else {
            TrafficBytes.ZERO
        }
        val wifi = if (filter != NetworkFilter.MOBILE) {
            stats.queryUid(ConnectivityManager.TYPE_WIFI, range)[uid] ?: TrafficBytes.ZERO
        } else {
            TrafficBytes.ZERO
        }
        return trafficBytesFor(mobile, wifi, filter)
    }

    private fun dailyTraffic(snapshot: DaySnapshot): DailyTraffic {
        val content = resolveTraffic(
            TrafficAggregator.merge(snapshot.mobileUids, snapshot.wifiUids)
        )
        return DailyTraffic(
            dayStartMillis = snapshot.range.dayStartMillis,
            dayEndMillis = snapshot.range.endMillis,
            deviceMobile = snapshot.deviceMobile,
            deviceWifi = snapshot.deviceWifi,
            appRows = content.first,
            sharedGroups = content.second
        )
    }

    private fun resolveTraffic(
        merged: Map<Int, UidUsage>
    ): Pair<List<TrafficRow>, List<SharedUidGroup>> {
        val appRows = ArrayList<TrafficRow>()
        val sharedGroups = ArrayList<SharedUidGroup>()
        for ((uid, usage) in merged) {
            val resolved = packages.resolve(uid)
            if (resolved.isSharedUid) {
                sharedGroups += SharedUidGroup(
                    uid = uid,
                    packageNames = resolved.packageNames,
                    mobileBytes = usage.mobileBytes,
                    wifiBytes = usage.wifiBytes
                )
            } else {
                appRows += TrafficRow(
                    uid = uid,
                    label = resolved.label,
                    packageNames = resolved.packageNames,
                    mobileBytes = usage.mobileBytes,
                    wifiBytes = usage.wifiBytes,
                    icon = resolved.icon,
                    openPackage = resolved.openPackage
                )
            }
        }
        return appRows to sharedGroups
    }

    private inline fun <T> queryState(block: () -> T): LoadState<T> =
        try {
            LoadState.Success(block())
        } catch (_: SecurityException) {
            LoadState.PermissionDenied
        } catch (_: RemoteException) {
            LoadState.Failure(ErrorKind.REMOTE_SERVICE)
        } catch (_: IllegalArgumentException) {
            LoadState.Failure(ErrorKind.INVALID_RANGE)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            LoadState.Failure(ErrorKind.UNKNOWN)
        } catch (_: Exception) {
            LoadState.Failure(ErrorKind.UNKNOWN)
        }

    private data class DaySnapshot(
        val range: DayRange,
        val deviceMobile: TrafficBytes,
        val deviceWifi: TrafficBytes,
        val mobileUids: Map<Int, TrafficBytes>,
        val wifiUids: Map<Int, TrafficBytes>
    )
}
