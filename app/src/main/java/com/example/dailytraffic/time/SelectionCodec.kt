package com.example.dailytraffic.time

data class SelectionState(
    val selectedDayStartMillis: Long,
    val followToday: Boolean,
    val rangeStartDayStartMillis: Long?,
    val rangeEndDayStartMillis: Long?
)

object SelectionCodec {
    private const val VERSION = "v1"
    private const val NONE = "-"

    fun encode(state: SelectionState): String = listOf(
        VERSION,
        state.selectedDayStartMillis,
        if (state.followToday) "1" else "0",
        state.rangeStartDayStartMillis ?: NONE,
        state.rangeEndDayStartMillis ?: NONE
    ).joinToString(";")

    fun decode(value: String?): SelectionState? {
        val parts = value?.split(';') ?: return null
        if (parts.size != 5 || parts[0] != VERSION) return null
        return try {
            val selected = parts[1].toLong()
            val follow = when (parts[2]) {
                "1" -> true
                "0" -> false
                else -> return null
            }
            val start = if (parts[3] == NONE) null else parts[3].toLong()
            val end = if (parts[4] == NONE) null else parts[4].toLong()
            if ((start == null) != (end == null)) return null
            if (start != null && start > end!!) return null
            SelectionState(selected, follow, start, end)
        } catch (_: NumberFormatException) {
            null
        }
    }
}
