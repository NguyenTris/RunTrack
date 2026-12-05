package com.example.runtrack.util

import com.example.runtrack.network.model.dashboard.ActivityItem
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

data class DailyDistance(
    val dayLabel: String, // e.g. "T2", "T3", etc.
    val dateLabel: String, // e.g. "01/12"
    val distanceKm: Double
)

data class Telemetry7DayReport(
    val totalDistanceKm: Double,
    val totalDurationSeconds: Int,
    val totalRuns: Int,
    val totalCalories: Int,
    val distanceFormatted: String, // "12.4"
    val durationFormatted: String, // "01:25" or "45:10"
    val runsFormatted: String, // "5"
    val caloriesFormatted: String, // "840"
    val dailyDistances: List<DailyDistance>,
    val prev7DayDistanceKm: Double,
    val distanceChangePercent: Double, // e.g. 12.5 or -5.0
    val distanceChangeFormatted: String, // "+12.5%" or "-5.0%"
    val avgPaceFormatted: String, // "5'18\""
    val avgSpeedFormatted: String // "11.3"
)

object TelemetryStatsHelper {

    fun generate7DayReport(
        activities: List<ActivityItem>,
        nowMillis: Long = System.currentTimeMillis()
    ): Telemetry7DayReport {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }

        // Today end timestamp
        val todayEnd = cal.timeInMillis

        // 7 days ago start timestamp (today - 6 days at 00:00:00)
        cal.add(Calendar.DAY_OF_YEAR, -6)
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val current7DaysStart = cal.timeInMillis

        // Previous 7 days start timestamp (today - 13 days at 00:00:00)
        cal.add(Calendar.DAY_OF_YEAR, -7)
        val prev7DaysStart = cal.timeInMillis

        var currentDistance = 0.0
        var currentDuration = 0
        var currentRuns = 0
        var currentCalories = 0

        var prevDistance = 0.0

        // Create 7 daily distance buckets for current 7 days
        val dailyMap = mutableMapOf<String, Double>()
        val dailyList = mutableListOf<DailyDistance>()

        val dayNames = arrayOf("CN", "T2", "T3", "T4", "T5", "T6", "T7")
        val dayCal = Calendar.getInstance()
        val sdfDate = SimpleDateFormat("dd/MM", Locale.US)

        // Pre-fill last 7 days (day 6 ago -> today)
        val dayKeys = mutableListOf<String>()
        val dayKeyToLabels = mutableMapOf<String, Pair<String, String>>()

        for (i in 6 downTo 0) {
            dayCal.timeInMillis = nowMillis
            dayCal.add(Calendar.DAY_OF_YEAR, -i)
            val key = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(dayCal.time)
            val dayOfWeek = dayNames[dayCal.get(Calendar.DAY_OF_WEEK) - 1]
            val dateStr = sdfDate.format(dayCal.time)

            dayKeys.add(key)
            dayKeyToLabels[key] = Pair(dayOfWeek, dateStr)
            dailyMap[key] = 0.0
        }

        for (act in activities) {
            val timestamp = parseActivityTimestamp(act)
            val dist = act.distance_km.toDouble().coerceAtLeast(0.0)
            val dur = if (act.duration_seconds > 0) act.duration_seconds else act.duration_minutes * 60
            val calCount = if (act.calories_burned > 0) act.calories_burned else (dist * 65.0).roundToInt()

            if (timestamp in current7DaysStart..todayEnd) {
                currentDistance += dist
                currentDuration += dur
                currentRuns += 1
                currentCalories += calCount

                val actKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(timestamp))
                if (dailyMap.containsKey(actKey)) {
                    dailyMap[actKey] = (dailyMap[actKey] ?: 0.0) + dist
                }
            } else if (timestamp in prev7DaysStart until current7DaysStart) {
                prevDistance += dist
            }
        }

        for (key in dayKeys) {
            val labels = dayKeyToLabels[key] ?: Pair("--", "--")
            val dist = dailyMap[key] ?: 0.0
            dailyList.add(DailyDistance(labels.first, labels.second, dist))
        }

        // Percentage change
        val percentChange = if (prevDistance > 0) {
            ((currentDistance - prevDistance) / prevDistance) * 100.0
        } else if (currentDistance > 0) {
            100.0
        } else {
            0.0
        }

        val changeFormatted = if (percentChange > 0) {
            String.format(Locale.US, "+%.1f%%", percentChange)
        } else {
            String.format(Locale.US, "%.1f%%", percentChange)
        }

        // Formats
        val distFormatted = String.format(Locale.US, "%.1f", currentDistance)
        val hrs = currentDuration / 3600
        val mins = (currentDuration % 3600) / 60
        val secs = currentDuration % 60
        val durFormatted = if (hrs > 0) {
            String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }

        val avgPaceFormatted = if (currentDistance > 0.01 && currentDuration > 0) {
            val paceSec = (currentDuration / currentDistance).roundToInt()
            val pMin = paceSec / 60
            val pSec = paceSec % 60
            String.format(Locale.US, "%d'%02d\"", pMin, pSec)
        } else {
            "--'--\""
        }

        val avgSpeedFormatted = if (currentDuration > 0) {
            val speed = currentDistance / (currentDuration / 3600.0)
            String.format(Locale.US, "%.1f", speed)
        } else {
            "0.0"
        }

        return Telemetry7DayReport(
            totalDistanceKm = currentDistance,
            totalDurationSeconds = currentDuration,
            totalRuns = currentRuns,
            totalCalories = currentCalories,
            distanceFormatted = distFormatted,
            durationFormatted = durFormatted,
            runsFormatted = currentRuns.toString(),
            caloriesFormatted = currentCalories.toString(),
            dailyDistances = dailyList,
            prev7DayDistanceKm = prevDistance,
            distanceChangePercent = percentChange,
            distanceChangeFormatted = changeFormatted,
            avgPaceFormatted = avgPaceFormatted,
            avgSpeedFormatted = avgSpeedFormatted
        )
    }

    private fun parseActivityTimestamp(act: ActivityItem): Long {
        val dateStr = act.created_at ?: act.start_time ?: act.run_date ?: return System.currentTimeMillis()
        val formats = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd"
        )
        for (pattern in formats) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                if (pattern.endsWith("'Z'")) {
                    sdf.timeZone = TimeZone.getTimeZone("UTC")
                }
                val date = sdf.parse(dateStr)
                if (date != null) return date.time
            } catch (_: Exception) {
            }
        }
        return System.currentTimeMillis()
    }
}
