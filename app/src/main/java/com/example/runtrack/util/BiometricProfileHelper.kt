package com.example.runtrack.util

import android.content.Context
import android.content.SharedPreferences
import java.util.Locale
import kotlin.math.roundToInt

data class HrZoneInfo(
    val zoneNumber: Int,
    val zoneName: String,
    val description: String,
    val minBpm: Int,
    val maxBpm: Int,
    val bpmRangeFormatted: String
)

data class BiometricAnalysisResult(
    val bmiValue: Double,
    val bmiFormatted: String, // "22.4"
    val bmiStatus: String, // "Bình thường"
    val hrMax: Int,
    val hrZones: List<HrZoneInfo>
)

object BiometricProfileHelper {

    private const val PREF_NAME = "pref_biometric"
    private const val KEY_GENDER = "gender"
    private const val KEY_AGE = "age"
    private const val KEY_HEIGHT = "height_cm"
    private const val KEY_WEIGHT = "weight_kg"
    private const val KEY_USE_CUSTOM_HRMAX = "use_custom_hrmax"
    private const val KEY_CUSTOM_HRMAX = "custom_hrmax"

    fun getPreferences(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    fun saveBiometrics(
        context: Context,
        gender: String,
        age: Int,
        heightCm: Double,
        weightKg: Double,
        useCustomHrmax: Boolean,
        customHrmax: Int
    ) {
        getPreferences(context).edit().apply {
            putString(KEY_GENDER, gender)
            putInt(KEY_AGE, age)
            putFloat(KEY_HEIGHT, heightCm.toFloat())
            putFloat(KEY_WEIGHT, weightKg.toFloat())
            putBoolean(KEY_USE_CUSTOM_HRMAX, useCustomHrmax)
            putInt(KEY_CUSTOM_HRMAX, customHrmax)
            apply()
        }
    }

    fun getSavedGender(context: Context): String =
        getPreferences(context).getString(KEY_GENDER, "NAM") ?: "NAM"

    fun getSavedAge(context: Context): Int =
        getPreferences(context).getInt(KEY_AGE, 25)

    fun getSavedHeight(context: Context): Double =
        getPreferences(context).getFloat(KEY_HEIGHT, 175.0f).toDouble()

    fun getSavedWeight(context: Context): Double =
        getPreferences(context).getFloat(KEY_WEIGHT, 68.0f).toDouble()

    fun getSavedUseCustomHrmax(context: Context): Boolean =
        getPreferences(context).getBoolean(KEY_USE_CUSTOM_HRMAX, false)

    fun getSavedCustomHrmax(context: Context): Int =
        getPreferences(context).getInt(KEY_CUSTOM_HRMAX, 195)

    fun calculateBiometrics(
        weightKg: Double,
        heightCm: Double,
        age: Int,
        useCustomHrmax: Boolean = false,
        customHrmax: Int = 195
    ): BiometricAnalysisResult {
        val safeWeight = weightKg.coerceAtLeast(1.0)
        val safeHeightCm = heightCm.coerceAtLeast(1.0)
        val heightM = safeHeightCm / 100.0
        val bmi = safeWeight / (heightM * heightM)

        val bmiStatus = when {
            bmi < 18.5 -> "Thiếu cân"
            bmi < 25.0 -> "Bình thường"
            bmi < 30.0 -> "Thừa cân"
            else -> "Béo phì"
        }

        val safeAge = age.coerceIn(10, 100)
        val calculatedHrMax = if (useCustomHrmax && customHrmax > 60) {
            customHrmax
        } else {
            220 - safeAge
        }

        val hrMax = calculatedHrMax.coerceIn(80, 230)

        val zones = listOf(
            createZoneInfo(1, "Zone 1", "Khởi động / Phục hồi", 0.50, 0.60, hrMax),
            createZoneInfo(2, "Zone 2", "Đốt mỡ / Dẻo dai", 0.60, 0.70, hrMax),
            createZoneInfo(3, "Zone 3", "Hiếu khí / Aerobic", 0.70, 0.80, hrMax),
            createZoneInfo(4, "Zone 4", "Kị khí / Anaerobic", 0.80, 0.90, hrMax),
            createZoneInfo(5, "Zone 5", "Tối đa / VO2Max", 0.90, 1.00, hrMax)
        )

        return BiometricAnalysisResult(
            bmiValue = bmi,
            bmiFormatted = String.format(Locale.US, "%.1f", bmi),
            bmiStatus = bmiStatus,
            hrMax = hrMax,
            hrZones = zones
        )
    }

    private fun createZoneInfo(
        zoneNumber: Int,
        name: String,
        desc: String,
        minRatio: Double,
        maxRatio: Double,
        hrMax: Int
    ): HrZoneInfo {
        val minBpm = (hrMax * minRatio).roundToInt()
        val maxBpm = (hrMax * maxRatio).roundToInt()
        return HrZoneInfo(
            zoneNumber = zoneNumber,
            zoneName = name,
            description = desc,
            minBpm = minBpm,
            maxBpm = maxBpm,
            bpmRangeFormatted = "$minBpm - $maxBpm BPM"
        )
    }
}
