package com.example.dailytraffic.domain

import android.graphics.drawable.Drawable

enum class NetworkFilter {
    ALL,
    MOBILE,
    WIFI
}

fun trafficBytesFor(
    mobileBytes: TrafficBytes,
    wifiBytes: TrafficBytes,
    filter: NetworkFilter
): TrafficBytes = when (filter) {
    NetworkFilter.ALL -> mobileBytes + wifiBytes
    NetworkFilter.MOBILE -> mobileBytes
    NetworkFilter.WIFI -> wifiBytes
}

data class TrafficBytes(
    val rx: Long,
    val tx: Long
) {
    val total: Long get() = rx + tx

    operator fun plus(other: TrafficBytes): TrafficBytes =
        TrafficBytes(rx + other.rx, tx + other.tx)

    companion object {
        val ZERO = TrafficBytes(0L, 0L)
    }
}

data class TrafficRow(
    val uid: Int,
    val label: String,
    val packageNames: List<String>,
    val mobileBytes: TrafficBytes,
    val wifiBytes: TrafficBytes,
    val icon: Drawable?,
    val openPackage: String? = null
) {
    fun bytesFor(filter: NetworkFilter): TrafficBytes =
        trafficBytesFor(mobileBytes, wifiBytes, filter)

    val canShowTrend: Boolean get() = uid >= 0 || uid == android.app.usage.NetworkStats.Bucket.UID_TETHERING
}

data class SharedUidGroup(
    val uid: Int,
    val packageNames: List<String>,
    val mobileBytes: TrafficBytes,
    val wifiBytes: TrafficBytes
) {
    fun bytesFor(filter: NetworkFilter): TrafficBytes =
        trafficBytesFor(mobileBytes, wifiBytes, filter)
}

data class UidUsage(
    val mobileBytes: TrafficBytes,
    val wifiBytes: TrafficBytes
) {
    fun bytesFor(filter: NetworkFilter): TrafficBytes =
        trafficBytesFor(mobileBytes, wifiBytes, filter)

    operator fun plus(other: UidUsage): UidUsage =
        UidUsage(mobileBytes + other.mobileBytes, wifiBytes + other.wifiBytes)
}

interface TrafficContent {
    val appRows: List<TrafficRow>
    val sharedGroups: List<SharedUidGroup>
}

data class DailyTraffic(
    val dayStartMillis: Long,
    val dayEndMillis: Long,
    val deviceMobile: TrafficBytes,
    val deviceWifi: TrafficBytes,
    override val appRows: List<TrafficRow>,
    override val sharedGroups: List<SharedUidGroup>
) : TrafficContent {
    fun deviceBytes(filter: NetworkFilter): TrafficBytes =
        trafficBytesFor(deviceMobile, deviceWifi, filter)
}

data class DailyUsagePoint(
    val dayStartMillis: Long,
    val bytes: TrafficBytes?
)

data class WeeklyUsage(
    val uid: Int,
    val endDayStartMillis: Long,
    val filter: NetworkFilter,
    val points: List<DailyUsagePoint>
)

data class RangeDayUsage(
    val dayStartMillis: Long,
    val mobileBytes: TrafficBytes?,
    val wifiBytes: TrafficBytes?,
    val byUid: Map<Int, UidUsage> = emptyMap()
) {
    fun uidBytes(uid: Int, filter: NetworkFilter): TrafficBytes? =
        if (bytesFor(filter) == null) null else byUid[uid]?.bytesFor(filter) ?: TrafficBytes.ZERO

    fun bytesFor(filter: NetworkFilter): TrafficBytes? =
        if (mobileBytes == null || wifiBytes == null) {
            null
        } else {
            trafficBytesFor(mobileBytes, wifiBytes, filter)
        }
}

data class RangeTraffic(
    val startDayStartMillis: Long,
    val endDayStartMillis: Long,
    val deviceMobile: TrafficBytes?,
    val deviceWifi: TrafficBytes?,
    val days: List<RangeDayUsage>,
    override val appRows: List<TrafficRow>,
    override val sharedGroups: List<SharedUidGroup>
) : TrafficContent {
    val complete: Boolean get() = days.all { it.mobileBytes != null && it.wifiBytes != null }

    fun deviceBytes(filter: NetworkFilter): TrafficBytes? =
        if (deviceMobile == null || deviceWifi == null) {
            null
        } else {
            trafficBytesFor(deviceMobile, deviceWifi, filter)
        }
}

sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data class Success<T>(val value: T) : LoadState<T>
    data object PermissionDenied : LoadState<Nothing>
    data class Failure(val kind: ErrorKind) : LoadState<Nothing>
}

enum class ErrorKind {
    SECURITY,
    REMOTE_SERVICE,
    INVALID_RANGE,
    UNKNOWN
}
