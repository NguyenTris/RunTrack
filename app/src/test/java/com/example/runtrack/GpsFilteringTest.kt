package com.example.runtrack

import com.example.runtrack.network.model.dashboard.RoutePointDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class GpsFilteringTest {

    data class MockLocationFix(
        val lat: Double,
        val lng: Double,
        val accuracy: Float,
        val timeMs: Long
    )

    private fun haversineDistanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return r * c
    }

    private fun filterAndRecordGpsPoints(
        fixes: List<MockLocationFix>,
        maxAccuracyMeters: Float = 30.0f,
        minDistanceDeltaMeters: Double = 2.0,
        maxSpeedMs: Double = 15.0
    ): Pair<List<RoutePointDto>, Double> {
        val recorded = mutableListOf<RoutePointDto>()
        var lastFix: MockLocationFix? = null
        var totalDistanceMeters = 0.0

        for (fix in fixes) {
            if (fix.accuracy > maxAccuracyMeters) {
                continue
            }

            val prev = lastFix
            if (prev != null) {
                val distDelta = haversineDistanceMeters(prev.lat, prev.lng, fix.lat, fix.lng)
                val timeSec = (fix.timeMs - prev.timeMs) / 1000.0
                val speedMs = if (timeSec > 0) distDelta / timeSec else 0.0

                if (distDelta > 80.0 && speedMs > maxSpeedMs) {
                    continue // Teleport spike
                }

                if (distDelta >= minDistanceDeltaMeters) {
                    totalDistanceMeters += distDelta
                    recorded.add(RoutePointDto(fix.lat, fix.lng))
                    lastFix = fix
                }
            } else {
                recorded.add(RoutePointDto(fix.lat, fix.lng))
                lastFix = fix
            }
        }
        return Pair(recorded, totalDistanceMeters)
    }

    @Test
    fun testStaleLocationAndInaccurateFixFiltering() {
        val rawFixes = listOf(
            MockLocationFix(10.8544354, 106.7721516, 150.0f, 1000L), // Stale low-accuracy fix (> 30m)
            MockLocationFix(10.8837275, 106.7842488, 5.0f, 2000L),   // Valid fix 1 (Start)
            MockLocationFix(10.8837590, 106.7842558, 8.0f, 3000L),   // Valid fix 2 (moved ~8m)
            MockLocationFix(10.8817763, 106.7826271, 3.0f, 4000L),   // Erroneous GPS jump (> 80m in 1s)
            MockLocationFix(10.8837676, 106.7842593, 6.0f, 5000L)    // Valid fix 3
        )

        val (recorded, totalDistance) = filterAndRecordGpsPoints(rawFixes)

        // Verify low accuracy stale fix (150m) was rejected
        assertFalse(recorded.any { it.lat == 10.8544354 && it.lng == 106.7721516 })

        // Verify teleport spike fix was rejected
        assertFalse(recorded.any { it.lat == 10.8817763 && it.lng == 106.7826271 })

        // Verify valid points were recorded
        assertEquals(2, recorded.size)
        assertEquals(10.8837275, recorded[0].lat, 0.0001)
        assertEquals(10.8837676, recorded[1].lat, 0.0001)

        // Verify distance does not include 3.5km jump
        assertTrue(totalDistance < 100.0)
    }

    @Test
    fun testContinuousRoutePointsPreservation() {
        // Simulated curved route with 6 points each 10 meters apart
        val curvedRoute = listOf(
            MockLocationFix(10.883000, 106.784000, 5.0f, 1000L),
            MockLocationFix(10.883100, 106.784100, 4.0f, 5000L),
            MockLocationFix(10.883200, 106.784300, 6.0f, 10000L),
            MockLocationFix(10.883350, 106.784400, 5.0f, 15000L),
            MockLocationFix(10.883500, 106.784350, 4.0f, 20000L),
            MockLocationFix(10.883650, 106.784200, 5.0f, 25000L)
        )

        val (recorded, totalDist) = filterAndRecordGpsPoints(curvedRoute)

        assertEquals(6, recorded.size)
        assertTrue(totalDist > 50.0)
    }
}
