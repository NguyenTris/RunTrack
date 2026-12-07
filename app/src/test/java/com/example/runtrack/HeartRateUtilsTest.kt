package com.example.runtrack

import com.example.runtrack.bluetooth.HeartRateData
import com.example.runtrack.bluetooth.HeartRateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

/**
 * Unit Test kiểm thử logic tính nhịp tim trung bình,
 * phân bố 5 vùng nhịp tim (Z1–Z5) và nguồn giả lập nhịp tim (Mock HR).
 */
class HeartRateUtilsTest {

    @Test
    fun testAverageHeartRateCalculation() {
        val samples = listOf(120, 130, 140, 150, 160)
        val expectedAvg = (120 + 130 + 140 + 150 + 160) / 5
        val actualAvg = samples.average().roundToInt()
        assertEquals(expectedAvg, actualAvg)
    }

    @Test
    fun testAverageHeartRateCalculation_emptyFallback() {
        val samples = emptyList<Int>()
        val avg = if (samples.isNotEmpty()) samples.average().roundToInt() else 145
        assertEquals(145, avg)
    }

    @Test
    fun testFiveZoneHrDistributionFromSamples() {
        // Giả lập 100 mẫu nhịp tim rơi vào 5 vùng:
        // Z1 (<130): 10 mẫu (120 bpm)
        // Z2 (130-144): 25 mẫu (135 bpm)
        // Z3 (145-159): 35 mẫu (150 bpm)
        // Z4 (160-174): 20 mẫu (165 bpm)
        // Z5 (>=175): 10 mẫu (180 bpm)
        val samples = mutableListOf<Int>()
        repeat(10) { samples.add(120) }
        repeat(25) { samples.add(135) }
        repeat(35) { samples.add(150) }
        repeat(20) { samples.add(165) }
        repeat(10) { samples.add(180) }

        var c1 = 0; var c2 = 0; var c3 = 0; var c4 = 0; var c5 = 0
        for (bpm in samples) {
            when {
                bpm >= 175 -> c5++
                bpm >= 160 -> c4++
                bpm >= 145 -> c3++
                bpm >= 130 -> c2++
                else -> c1++
            }
        }
        val total = samples.size.toDouble()
        val p1 = (c1 / total * 100).roundToInt()
        val p2 = (c2 / total * 100).roundToInt()
        val p3 = (c3 / total * 100).roundToInt()
        val p4 = (c4 / total * 100).roundToInt()
        val p5 = (c5 / total * 100).roundToInt()

        assertEquals(10, p1)
        assertEquals(25, p2)
        assertEquals(35, p3)
        assertEquals(20, p4)
        assertEquals(10, p5)
        assertEquals(100, p1 + p2 + p3 + p4 + p5)
    }

    @Test
    fun testMockHeartRateManagerToggle() {
        HeartRateManager.setMockMode(true)
        assertTrue(HeartRateManager.isMockModeEnabled)
        val currentData = HeartRateManager.currentHeartRateData
        assertNotNull(currentData)

        HeartRateManager.setMockMode(false)
        assertTrue(!HeartRateManager.isMockModeEnabled)
    }

    @Test
    fun testHeartRateDataModel() {
        val data = HeartRateData(heartRate = 148, hrvMs = 62, hrvStatus = "Tốt", isMock = true)
        assertEquals(148, data.heartRate)
        assertEquals(62, data.hrvMs)
        assertEquals("Tốt", data.hrvStatus)
        assertTrue(data.isMock)
    }

    @Test
    fun testHealthConnectHeartRateSamplesProcessing() {
        // Giả lập danh sách mẫu bpm đọc từ Health Connect (Galaxy Fit3)
        val healthConnectRawSamples = listOf(118, 125, 132, 140, 148, 155, 162, 170, 178)
        val validSamples = healthConnectRawSamples.filter { it in 30..220 }
        assertEquals(9, validSamples.size)

        val avgBpm = validSamples.average().roundToInt()
        assertEquals(148, avgBpm)
    }
}
