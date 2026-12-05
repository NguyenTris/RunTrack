package com.example.runtrack

import com.example.runtrack.network.model.dashboard.ActivityItem
import com.example.runtrack.util.CumulativeStatsHelper
import org.junit.Assert.assertEquals
import org.junit.Test

class CumulativeStatsTest {

    @Test
    fun testEmptyActivitiesFallback() {
        val result = CumulativeStatsHelper.calculateStats(emptyList())
        assertEquals("0.0", result.distanceDisplay)
        assertEquals("00:00", result.durationDisplay)
        assertEquals("0'00\"", result.paceDisplay)
        assertEquals("--", result.cadenceDisplay)
    }

    @Test
    fun testCumulativeStatsCalculation() {
        val activities = listOf(
            ActivityItem(
                id = "1",
                distance_km = 5.0f,
                duration_seconds = 1500,
                avg_cadence = 170
            ),
            ActivityItem(
                id = "2",
                distance_km = 10.0f,
                duration_seconds = 3300,
                avg_cadence = 180
            )
        )

        val result = CumulativeStatsHelper.calculateStats(activities)
        assertEquals("15.0", result.distanceDisplay)
        assertEquals("01:20", result.durationDisplay)
        assertEquals("5'20\"", result.paceDisplay)
        assertEquals("175", result.cadenceDisplay)
    }
}
