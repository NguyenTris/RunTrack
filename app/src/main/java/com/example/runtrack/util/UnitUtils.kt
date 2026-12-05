package com.example.runtrack.util

import android.content.Context
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Shared utility for system measurement units (Metric vs Imperial).
 * Handles unit system reading, value conversions, and unit label formatting.
 */
object UnitUtils {

    private const val PREFS_RUN_PREF = "runtrack_run_preferences"
    private const val PREFS_UNITS = "runtrack_units_settings"
    private const val KEY_UNIT_SYSTEM = "unit_system"

    const val UNIT_METRIC = "METRIC"
    const val UNIT_IMPERIAL = "IMPERIAL"

    const val KM_TO_MILE = 0.621371
    const val MILE_TO_KM = 1.60934

    fun isImperial(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_RUN_PREF, Context.MODE_PRIVATE)
        val system = prefs.getString(KEY_UNIT_SYSTEM, null) ?: run {
            context.getSharedPreferences(PREFS_UNITS, Context.MODE_PRIVATE)
                .getString(KEY_UNIT_SYSTEM, UNIT_METRIC) ?: UNIT_METRIC
        }
        return UNIT_IMPERIAL.equals(system, ignoreCase = true)
    }

    fun getDistanceUnit(context: Context, uppercase: Boolean = false): String {
        val unit = if (isImperial(context)) "mi" else "km"
        return if (uppercase) unit.uppercase(Locale.US) else unit
    }

    fun getSpeedUnit(context: Context, uppercase: Boolean = false): String {
        val unit = if (isImperial(context)) "mph" else "km/h"
        return if (uppercase) unit.uppercase(Locale.US) else unit
    }

    fun getPaceUnit(context: Context, uppercase: Boolean = false): String {
        val unit = if (isImperial(context)) "min/mi" else "min/km"
        return if (uppercase) unit.uppercase(Locale.US) else unit
    }

    fun convertDistance(context: Context, distanceKm: Double): Double {
        return if (isImperial(context)) distanceKm * KM_TO_MILE else distanceKm
    }

    fun convertSpeed(context: Context, speedKmh: Double): Double {
        return if (isImperial(context)) speedKmh * KM_TO_MILE else speedKmh
    }

    fun convertPaceSeconds(context: Context, paceSecPerKm: Int): Int {
        if (paceSecPerKm <= 0) return 0
        return if (isImperial(context)) {
            (paceSecPerKm / KM_TO_MILE).roundToInt()
        } else {
            paceSecPerKm
        }
    }

    fun formatDistanceValue(context: Context, distanceKm: Double, decimals: Int = 2): String {
        val converted = convertDistance(context, distanceKm)
        val pattern = if (decimals == 1) "%.1f" else "%.2f"
        return String.format(Locale.US, pattern, converted)
    }

    fun formatDistance(context: Context, distanceKm: Double, decimals: Int = 2, uppercaseUnit: Boolean = false): String {
        val valStr = formatDistanceValue(context, distanceKm, decimals)
        val unitStr = getDistanceUnit(context, uppercaseUnit)
        return "$valStr $unitStr"
    }

    fun formatSpeedValue(context: Context, speedKmh: Double, decimals: Int = 1): String {
        val converted = convertSpeed(context, speedKmh)
        return String.format(Locale.US, "%.${decimals}f", converted)
    }

    fun formatPaceValue(context: Context, paceSecPerKm: Int): String {
        val paceSec = convertPaceSeconds(context, paceSecPerKm)
        if (paceSec <= 0) return "--'--"
        val mins = paceSec / 60
        val secs = paceSec % 60
        return String.format(Locale.US, "%d'%02d\"", mins, secs)
    }

    fun formatPace(context: Context, paceSecPerKm: Int, includeUnit: Boolean = false): String {
        val pStr = formatPaceValue(context, paceSecPerKm)
        return if (includeUnit) "$pStr ${getPaceUnit(context)}" else pStr
    }
}
