package com.example.runtrack.util

import android.content.Context
import android.location.LocationManager
import java.util.Calendar

object SunsetCalculator {

    /**
     * Determines whether it is currently night (between sunset and sunrise).
     * If GPS location is available, uses lat/lon for calculation.
     * Otherwise, falls back to local hour (sunset at 18:00, sunrise at 06:00).
     */
    fun isNightTime(context: Context): Boolean {
        val calendar = Calendar.getInstance()
        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        val minute = calendar.get(Calendar.MINUTE)
        val currentMinutes = hour * 60 + minute

        val (sunriseMinutes, sunsetMinutes) = getSunriseSunsetMinutes(context, calendar)

        return currentMinutes < sunriseMinutes || currentMinutes >= sunsetMinutes
    }

    private fun getSunriseSunsetMinutes(context: Context, calendar: Calendar): Pair<Int, Int> {
        val defaultSunrise = 6 * 60 // 06:00 AM
        val defaultSunset = 18 * 60 // 06:00 PM

        val location = try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            lm?.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: lm?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        } catch (_: SecurityException) {
            null
        }

        if (location != null) {
            val dayOfYear = calendar.get(Calendar.DAY_OF_YEAR)
            val approxSunrise = calculateSunEventMinutes(location.latitude, location.longitude, dayOfYear, isSunrise = true)
            val approxSunset = calculateSunEventMinutes(location.latitude, location.longitude, dayOfYear, isSunrise = false)
            if (approxSunrise != null && approxSunset != null) {
                return Pair(approxSunrise, approxSunset)
            }
        }

        return Pair(defaultSunrise, defaultSunset)
    }

    private fun calculateSunEventMinutes(lat: Double, lon: Double, dayOfYear: Int, isSunrise: Boolean): Int? {
        return try {
            val declination = 23.45 * Math.sin(Math.toRadians(360.0 / 365.0 * (dayOfYear - 81)))
            val latRad = Math.toRadians(lat)
            val decRad = Math.toRadians(declination)

            val cosHourAngle = -Math.tan(latRad) * Math.tan(decRad)
            if (cosHourAngle > 1.0 || cosHourAngle < -1.0) {
                return if (isSunrise) 6 * 60 else 18 * 60
            }

            val hourAngle = Math.toDegrees(Math.acos(cosHourAngle))
            val sunMinutes = if (isSunrise) (12.0 - hourAngle / 15.0) * 60.0 else (12.0 + hourAngle / 15.0) * 60.0

            val timezoneOffsetHours = Calendar.getInstance().timeZone.rawOffset / (1000.0 * 3600.0)
            val localSunMinutes = sunMinutes - (lon / 15.0 - timezoneOffsetHours) * 60.0

            localSunMinutes.toInt().coerceIn(0, 24 * 60 - 1)
        } catch (_: Exception) {
            null
        }
    }
}
