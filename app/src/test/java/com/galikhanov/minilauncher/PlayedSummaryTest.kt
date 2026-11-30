package com.galikhanov.minilauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayedSummaryTest {

    @Test
    fun neverLaunchedHasNone() {
        assertNull(playedSummary(0, 0))
    }

    @Test
    fun aLaunchThatNeverPlayedIsUnderAMinute() {
        assertEquals("Once, under a minute", playedSummary(1, 0))
        assertEquals("Once, under a minute", playedSummary(1, 59_999))
    }

    @Test
    fun minutesBelowAnHour() {
        assertEquals("3 times, 1 min", playedSummary(3, 60_000))
        assertEquals("3 times, 59 min", playedSummary(3, 59 * 60_000L + 59_999))
    }

    @Test
    fun hoursWithAndWithoutMinutes() {
        assertEquals("12 times, 2 h", playedSummary(12, 2 * 3_600_000L))
        assertEquals("12 times, 4 h 20 min", playedSummary(12, 4 * 3_600_000L + 20 * 60_000L))
    }
}
