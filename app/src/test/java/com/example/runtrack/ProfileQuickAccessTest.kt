package com.example.runtrack

import com.example.runtrack.network.model.dashboard.ActivityItem
import com.example.runtrack.util.BiometricProfileHelper
import com.example.runtrack.util.HudMetricType
import com.example.runtrack.util.TelemetryStatsHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ProfileQuickAccessTest {

    @Test
    fun testTelemetry7DayReportCalculation() {
        val now = System.currentTimeMillis()
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)

        // Activity 2 days ago (current 7 days)
        val actCurrent = ActivityItem(
            id = "1",
            distance_km = 5.0f,
            duration_seconds = 1800, // 30 mins
            calories_burned = 320,
            created_at = sdf.format(Date(now - 2 * 86400 * 1000L))
        )

        // Activity 9 days ago (prev 7 days)
        val actPrev = ActivityItem(
            id = "2",
            distance_km = 4.0f,
            duration_seconds = 1500,
            calories_burned = 260,
            created_at = sdf.format(Date(now - 9 * 86400 * 1000L))
        )

        val report = TelemetryStatsHelper.generate7DayReport(listOf(actCurrent, actPrev), now)

        assertEquals("5.0", report.distanceFormatted)
        assertEquals("30:00", report.durationFormatted)
        assertEquals("1", report.runsFormatted)
        assertEquals("320", report.caloriesFormatted)
        assertEquals("6'00\"", report.avgPaceFormatted)
        assertEquals("10.0", report.avgSpeedFormatted)

        // Distance increased from 4.0km to 5.0km => +25.0%
        assertEquals(25.0, report.distanceChangePercent, 0.1)
        assertEquals("+25.0%", report.distanceChangeFormatted)
        assertEquals(7, report.dailyDistances.size)
    }

    @Test
    fun testBiometricBmiAndHrZonesCalculation() {
        // Normal BMI test: 68kg, 175cm => BMI = 22.20 (Bình thường)
        val result = BiometricProfileHelper.calculateBiometrics(
            weightKg = 68.0,
            heightCm = 175.0,
            age = 25,
            useCustomHrmax = false
        )

        assertEquals("22.2", result.bmiFormatted)
        assertEquals("Bình thường", result.bmiStatus)

        // HRmax for age 25 = 220 - 25 = 195 bpm
        assertEquals(195, result.hrMax)
        assertEquals(5, result.hrZones.size)

        // Zone 1: 50% - 60% of 195 => 98 - 117 BPM
        assertEquals(1, result.hrZones[0].zoneNumber)
        assertEquals(98, result.hrZones[0].minBpm)
        assertEquals(117, result.hrZones[0].maxBpm)

        // Zone 5: 90% - 100% of 195 => 176 - 195 BPM
        assertEquals(5, result.hrZones[4].zoneNumber)
        assertEquals(176, result.hrZones[4].minBpm)
        assertEquals(195, result.hrZones[4].maxBpm)
    }

    @Test
    fun testBiometricCustomHrMaxAndObeseBmi() {
        // Obese test: 100kg, 160cm => BMI = 39.06 (Béo phì)
        val result = BiometricProfileHelper.calculateBiometrics(
            weightKg = 100.0,
            heightCm = 160.0,
            age = 40,
            useCustomHrmax = true,
            customHrmax = 180
        )

        assertEquals("Béo phì", result.bmiStatus)
        assertEquals(180, result.hrMax)
    }

    @Test
    fun testHudMetricTypeFromKey() {
        assertEquals(HudMetricType.DURATION, HudMetricType.fromKey("DURATION"))
        assertEquals(HudMetricType.PACE, HudMetricType.fromKey("pace"))
        assertEquals(HudMetricType.SPEED, HudMetricType.fromKey("SPEED"))
        assertEquals(HudMetricType.CALORIES, HudMetricType.fromKey("calories"))
        assertEquals(HudMetricType.HEART_RATE, HudMetricType.fromKey("HEART_RATE"))
        assertEquals(HudMetricType.DURATION, HudMetricType.fromKey("INVALID_KEY"))
    }
}
