package com.example.runtrack.util

import com.example.runtrack.network.model.dashboard.ActivityItem
import java.util.Locale

data class CumulativeStatsResult(
    val distanceDisplay: String,
    val durationDisplay: String,
    val paceDisplay: String,
    val caloriesDisplay: String
)

object CumulativeStatsHelper {

    fun calculateStats(activities: List<ActivityItem>): CumulativeStatsResult {
        if (activities.isEmpty()) {
            return CumulativeStatsResult(
                distanceDisplay = "0.0",
                durationDisplay = "00:00",
                paceDisplay = "0'00\"",
                caloriesDisplay = "0"
            )
        }

        var totalDistanceKm = 0.0
        var totalDurationSeconds = 0L
        var totalCaloriesBurned = 0L

        for (item in activities) {
            val dist = item.distance_km.toDouble()
            if (dist > 0) {
                totalDistanceKm += dist
            }
            val durSec = if (item.duration_seconds > 0) {
                item.duration_seconds.toLong()
            } else {
                item.duration_minutes.toLong() * 60L
            }
            if (durSec > 0) {
                totalDurationSeconds += durSec
            }
            if (item.calories_burned > 0) {
                totalCaloriesBurned += item.calories_burned.toLong()
            }
        }

        val distanceFormatted = String.format(Locale.US, "%,.1f", totalDistanceKm)

        val totalHours = totalDurationSeconds / 3600
        val totalMinutes = (totalDurationSeconds % 3600) / 60
        val durationFormatted = String.format(Locale.US, "%02d:%02d", totalHours, totalMinutes)

        val paceFormatted = if (totalDistanceKm > 0 && totalDurationSeconds > 0) {
            val paceSecPerKm = totalDurationSeconds.toDouble() / totalDistanceKm
            val pMin = (paceSecPerKm / 60).toInt()
            val pSec = (paceSecPerKm % 60).toInt()
            String.format(Locale.US, "%d'%02d\"", pMin, pSec)
        } else {
            "0'00\""
        }

        val caloriesFormatted = String.format(Locale.US, "%,d", totalCaloriesBurned)

        return CumulativeStatsResult(
            distanceDisplay = distanceFormatted,
            durationDisplay = durationFormatted,
            paceDisplay = paceFormatted,
            caloriesDisplay = caloriesFormatted
        )
    }
}
