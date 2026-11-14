package com.example.dailytraffic

import com.example.dailytraffic.time.SelectionCodec
import com.example.dailytraffic.time.SelectionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SelectionCodecTest {
    @Test
    fun roundTripsSingleDaySelection() {
        val state = SelectionState(100L, true, null, null)

        assertEquals(state, SelectionCodec.decode(SelectionCodec.encode(state)))
    }

    @Test
    fun roundTripsRangeSelection() {
        val state = SelectionState(200L, false, 100L, 200L)

        assertEquals(state, SelectionCodec.decode(SelectionCodec.encode(state)))
    }

    @Test
    fun rejectsMalformedOrPartialRangeState() {
        assertNull(SelectionCodec.decode(null))
        assertNull(SelectionCodec.decode("bad"))
        assertNull(SelectionCodec.decode("v1;1;0;100;-"))
        assertNull(SelectionCodec.decode("v1;1;0;200;100"))
        assertNull(SelectionCodec.decode("v1;1;maybe;-;-"))
    }
}
