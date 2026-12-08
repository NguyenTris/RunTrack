package com.example.runtrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsFilteringTest {

    @Test
    fun rejectsNetworkProviderAndAcceptsGpsProvider() {
        val filter = GpsTrackFilter(GpsTrackFilter.MODE_BALANCED)

        val networkFix = GpsFix(
            lat = 10.8700,
            lng = 106.8030,
            accuracyMeters = 8.0f,
            timeMs = 1_000L,
            provider = GpsTrackFilter.PROVIDER_NETWORK
        )
        val networkResult = filter.evaluate(networkFix)
        assertFalse(networkResult.acceptedForTrack)
        assertFalse(networkResult.validForNavigation)
        assertEquals(GpsRejectReason.INVALID_PROVIDER, networkResult.rejectReason)
        assertEquals(0.0, networkResult.distanceDeltaMeters, 1e-6)

        val gpsFix = networkFix.copy(timeMs = 2_000L, provider = GpsTrackFilter.PROVIDER_GPS)
        val gpsResult = filter.evaluate(gpsFix)
        assertTrue(gpsResult.acceptedForTrack)
        assertTrue(gpsResult.validForNavigation)
        assertEquals(GpsRejectReason.NONE, gpsResult.rejectReason)
    }

    @Test
    fun blocksStationaryGpsDriftWithinAccuracyRadius() {
        val filter = GpsTrackFilter(GpsTrackFilter.MODE_BALANCED)
        var totalDistanceMeters = 0.0

        val startFix = GpsFix(10.870000, 106.803000, accuracyMeters = 15.0f, timeMs = 1_000L)
        val startResult = filter.evaluate(startFix)
        assertTrue(startResult.acceptedForTrack)
        totalDistanceMeters += startResult.distanceDeltaMeters

        // Dịch chuyển ~8m (< 15 * 0.65 = 9.75m) phải bị chặn do nằm trong vùng sai số đứng yên
        val driftFix = GpsFix(10.870072, 106.803000, accuracyMeters = 15.0f, timeMs = 4_000L)
        val actualShift = GpsTrackFilter.haversineMeters(startFix.lat, startFix.lng, driftFix.lat, driftFix.lng)
        assertTrue("Expected ~8m shift, got $actualShift", actualShift in 7.5..8.5)

        val driftResult = filter.evaluate(driftFix)
        assertFalse(driftResult.acceptedForTrack)
        assertTrue(driftResult.validForNavigation)
        assertEquals(GpsRejectReason.BELOW_DEADBAND, driftResult.rejectReason)
        assertEquals(0.0, driftResult.distanceDeltaMeters, 1e-6)

        totalDistanceMeters += driftResult.distanceDeltaMeters
        assertEquals(0.0, totalDistanceMeters, 1e-6)
    }

    @Test
    fun blocksTeleportSpikeBySpeedAndShortWindowJump() {
        assertTrue(GpsTrackFilter.isTeleportSpike(distDeltaMeters = 60.0, timeDeltaSec = 5.0))
        assertTrue(GpsTrackFilter.isTeleportSpike(distDeltaMeters = 36.0, timeDeltaSec = 3.0))
        assertFalse(GpsTrackFilter.isTeleportSpike(distDeltaMeters = 12.0, timeDeltaSec = 4.0))

        val filter = GpsTrackFilter(GpsTrackFilter.MODE_BALANCED)
        val base = GpsFix(10.870000, 106.803000, accuracyMeters = 5.0f, timeMs = 1_000L)
        assertTrue(filter.evaluate(base).acceptedForTrack)

        // Nhảy > 35m trong <= 3s (~44m trong 2s)
        val shortJump = GpsFix(10.870400, 106.803000, accuracyMeters = 5.0f, timeMs = 3_000L)
        val shortJumpResult = filter.evaluate(shortJump)
        assertFalse(shortJumpResult.acceptedForTrack)
        assertFalse(shortJumpResult.validForNavigation)
        assertEquals(GpsRejectReason.TELEPORT_SPIKE, shortJumpResult.rejectReason)
        assertEquals(0.0, shortJumpResult.distanceDeltaMeters, 1e-6)

        // Tốc độ > 11.5 m/s trong cửa sổ dài hơn (~66m trong 5s => ~13.3 m/s)
        val fastSpike = GpsFix(10.870600, 106.803000, accuracyMeters = 5.0f, timeMs = 6_000L)
        val fastSpikeResult = filter.evaluate(fastSpike)
        assertFalse(fastSpikeResult.acceptedForTrack)
        assertFalse(fastSpikeResult.validForNavigation)
        assertEquals(GpsRejectReason.TELEPORT_SPIKE, fastSpikeResult.rejectReason)
    }

    @Test
    fun acceptsGenuineOutdoorRunningSequenceAndFiltersLowAccuracy() {
        val filter = GpsTrackFilter(GpsTrackFilter.MODE_BALANCED)
        val staleInaccurate = GpsFix(10.854435, 106.772151, accuracyMeters = 150.0f, timeMs = 500L)
        val staleResult = filter.evaluate(staleInaccurate)
        assertFalse(staleResult.acceptedForTrack)
        assertEquals(GpsRejectReason.LOW_ACCURACY, staleResult.rejectReason)

        val runFixes = listOf(
            GpsFix(10.883000, 106.784000, accuracyMeters = 5.0f, timeMs = 1_000L),
            GpsFix(10.883110, 106.784040, accuracyMeters = 4.5f, timeMs = 5_000L),
            GpsFix(10.883220, 106.784090, accuracyMeters = 5.5f, timeMs = 9_000L),
            GpsFix(10.883330, 106.784130, accuracyMeters = 5.0f, timeMs = 13_000L),
            GpsFix(10.883440, 106.784170, accuracyMeters = 4.0f, timeMs = 17_000L),
            GpsFix(10.883550, 106.784200, accuracyMeters = 5.0f, timeMs = 21_000L)
        )

        var acceptedCount = 0
        var totalDistanceMeters = 0.0
        for (fix in runFixes) {
            val res = filter.evaluate(fix)
            assertTrue("Expected genuine run fix to be accepted", res.acceptedForTrack)
            assertEquals(GpsRejectReason.NONE, res.rejectReason)
            acceptedCount++
            totalDistanceMeters += res.distanceDeltaMeters
        }

        assertEquals(runFixes.size, acceptedCount)
        assertTrue("Expected total distance > 55m, got $totalDistanceMeters", totalDistanceMeters in 55.0..80.0)
    }

    @Test
    fun autoPauseDoesNotResumeOnSingleNoisyFix() {
        val filter = GpsTrackFilter(GpsTrackFilter.MODE_BALANCED)
        val start = GpsFix(10.870000, 106.803000, accuracyMeters = 5.0f, timeMs = 1_000L, hasSpeed = false)
        assertEquals(AutoPauseAction.NONE, filter.evaluate(start, currentlyAutoPaused = false).autoPauseAction)

        // Đứng yên (dịch chuyển ~1m < deadband) -> kích hoạt PAUSE
        val stopped = GpsFix(10.870009, 106.803000, accuracyMeters = 5.0f, timeMs = 5_000L, hasSpeed = false)
        assertEquals(AutoPauseAction.PAUSE, filter.evaluate(stopped, currentlyAutoPaused = false).autoPauseAction)

        // 1 fix nhiễu đơn lẻ nhảy ~12m trong 4s khi đang Auto-Pause -> KHÔNG được RESUME ngay
        val singleNoisyMove = GpsFix(10.870117, 106.803000, accuracyMeters = 5.0f, timeMs = 9_000L, hasSpeed = false)
        assertEquals(AutoPauseAction.NONE, filter.evaluate(singleNoisyMove, currentlyAutoPaused = true).autoPauseAction)

        // Fix đứng yên kế tiếp phải reset bộ đếm resume
        val backToStill = GpsFix(10.870120, 106.803000, accuracyMeters = 5.0f, timeMs = 13_000L, hasSpeed = false)
        assertEquals(AutoPauseAction.NONE, filter.evaluate(backToStill, currentlyAutoPaused = true).autoPauseAction)

        // Chỉ khi có 2 fix di chuyển thật liên tiếp mới RESUME
        val realMove1 = GpsFix(10.870230, 106.803000, accuracyMeters = 5.0f, timeMs = 17_000L, hasSpeed = false)
        val realMove2 = GpsFix(10.870340, 106.803000, accuracyMeters = 5.0f, timeMs = 21_000L, hasSpeed = false)
        assertEquals(AutoPauseAction.NONE, filter.evaluate(realMove1, currentlyAutoPaused = true).autoPauseAction)
        assertEquals(AutoPauseAction.RESUME, filter.evaluate(realMove2, currentlyAutoPaused = true).autoPauseAction)
    }
}
