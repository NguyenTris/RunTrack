package com.example.runtrack.util

import android.content.Context
import android.content.SharedPreferences
import com.example.runtrack.R

enum class HudMetricType(
    val key: String,
    val displayName: String,
    val iconResId: Int,
    val defaultSampleValue: String,
    val unitLabel: String
) {
    DURATION("DURATION", "Thời gian", R.drawable.ic_clock, "28:47", "ELAPSED"),
    PACE("PACE", "Pace TB", R.drawable.ic_compass, "5'18\"", "/KM TARGET"),
    SPEED("SPEED", "Tốc độ km/h", R.drawable.ic_thunderbolt, "11.3", "KM/H"),
    CALORIES("CALORIES", "Calo KCAL", R.drawable.ic_flame, "352", "KCAL"),
    HEART_RATE("HEART_RATE", "Nhịp tim BPM", R.drawable.ic_pink_heart, "156", "BPM (ZONE 4)");

    companion object {
        fun fromKey(key: String): HudMetricType {
            return values().find { it.key.equals(key, ignoreCase = true) } ?: DURATION
        }
    }
}

object HudConfigManager {

    private const val PREF_NAME = "pref_hud_config"
    private const val KEY_METRIC_1 = "metric_1"
    private const val KEY_METRIC_2 = "metric_2"
    private const val KEY_METRIC_3 = "metric_3"

    const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
    const val KEY_VIBRATE_EVERY_1KM = "vibrate_every_1km"

    fun getPreferences(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    fun getSavedMetrics(context: Context): List<HudMetricType> {
        val prefs = getPreferences(context)
        val m1 = HudMetricType.fromKey(prefs.getString(KEY_METRIC_1, HudMetricType.DURATION.key)!!)
        val m2 = HudMetricType.fromKey(prefs.getString(KEY_METRIC_2, HudMetricType.PACE.key)!!)
        val m3 = HudMetricType.fromKey(prefs.getString(KEY_METRIC_3, HudMetricType.HEART_RATE.key)!!)
        return listOf(m1, m2, m3)
    }

    fun saveMetrics(context: Context, metrics: List<HudMetricType>) {
        if (metrics.size != 3) return
        getPreferences(context).edit().apply {
            putString(KEY_METRIC_1, metrics[0].key)
            putString(KEY_METRIC_2, metrics[1].key)
            putString(KEY_METRIC_3, metrics[2].key)
            apply()
        }
    }

    fun getKeepScreenOn(context: Context): Boolean =
        getPreferences(context).getBoolean(KEY_KEEP_SCREEN_ON, true)

    fun saveKeepScreenOn(context: Context, enabled: Boolean) {
        getPreferences(context).edit().putBoolean(KEY_KEEP_SCREEN_ON, enabled).apply()
    }

    fun getVibrateEvery1Km(context: Context): Boolean =
        getPreferences(context).getBoolean(KEY_VIBRATE_EVERY_1KM, true)

    fun saveVibrateEvery1Km(context: Context, enabled: Boolean) {
        getPreferences(context).edit().putBoolean(KEY_VIBRATE_EVERY_1KM, enabled).apply()
    }
}
