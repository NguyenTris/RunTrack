package com.example.runtrack.util

import com.example.runtrack.network.model.dashboard.ActivityItem
import java.util.Locale

data class CumulativeStatsResult(
    val distanceDisplay: String,
    val durationDisplay: String,
    val paceDisplay: String,
    val cadenceDisplay: String
)

object CumulativeStatsHelper {

    fun calculateStats(activities: List<ActivityItem>): CumulativeStatsResult {
        if (activities.isEmpty()) {
            return CumulativeStatsResult(
                distanceDisplay = "0.0",
                durationDisplay = "00:00",
                paceDisplay = "0'00\"",
                cadenceDisplay = "--"
            )
        }

        var totalDistanceKm = 0.0
        var totalDurationSeconds = 0L
        val validCadences = mutableListOf<Int>()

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
            val cad = item.avg_cadence ?: item.cadence
            if (cad != null && cad > 0) {
                validCadences.add(cad)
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

        val cadenceFormatted = if (validCadences.isNotEmpty()) {
            val avgCadence = validCadences.average().toInt()
            avgCadence.toString()
        } else {
            "--"
        }

        return CumulativeStatsResult(
            distanceDisplay = distanceFormatted,
            durationDisplay = durationFormatted,
            paceDisplay = paceFormatted,
            cadenceDisplay = cadenceFormatted
        )
    }
}
