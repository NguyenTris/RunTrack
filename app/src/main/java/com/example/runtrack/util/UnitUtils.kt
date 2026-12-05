package com.example.runtrack.util

import android.content.Context
import java.util.Locale

/**
 * Shared utility for system measurement units.
 * Standardized exclusively to Metric units (km, km/h, min/km).
 */
object UnitUtils {

    const val UNIT_METRIC = "METRIC"

    fun isImperial(context: Context): Boolean = false

    fun getDistanceUnit(context: Context, uppercase: Boolean = false): String {
        return if (uppercase) "KM" else "km"
    }

    fun getSpeedUnit(context: Context, uppercase: Boolean = false): String {
        return if (uppercase) "KM/H" else "km/h"
    }

    fun getPaceUnit(context: Context, uppercase: Boolean = false): String {
        return if (uppercase) "MIN/KM" else "min/km"
    }

    fun convertDistance(context: Context, distanceKm: Double): Double = distanceKm

    fun convertSpeed(context: Context, speedKmh: Double): Double = speedKmh

    fun convertPaceSeconds(context: Context, paceSecPerKm: Int): Int = paceSecPerKm

    fun formatDistanceValue(context: Context, distanceKm: Double, decimals: Int = 2): String {
        val pattern = if (decimals == 1) "%.1f" else "%.2f"
        return String.format(Locale.US, pattern, distanceKm)
    }

    fun formatDistance(context: Context, distanceKm: Double, decimals: Int = 2, uppercaseUnit: Boolean = false): String {
        val valStr = formatDistanceValue(context, distanceKm, decimals)
        val unitStr = getDistanceUnit(context, uppercaseUnit)
        return "$valStr $unitStr"
    }

    fun formatSpeedValue(context: Context, speedKmh: Double, decimals: Int = 1): String {
        return String.format(Locale.US, "%.${decimals}f", speedKmh)
    }

    fun formatPaceValue(context: Context, paceSecPerKm: Int): String {
        if (paceSecPerKm <= 0) return "--'--"
        val mins = paceSecPerKm / 60
        val secs = paceSecPerKm % 60
        return String.format(Locale.US, "%d'%02d\"", mins, secs)
    }

    fun formatPace(context: Context, paceSecPerKm: Int, includeUnit: Boolean = false): String {
        val pStr = formatPaceValue(context, paceSecPerKm)
        return if (includeUnit) "$pStr ${getPaceUnit(context)}" else pStr
    }
}
