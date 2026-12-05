package com.example.runtrack.util

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import com.example.runtrack.settings.HudThemeMode

object ThemeUtils {
    private const val PREFS_NAME = "runtrack_theme_settings"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_AUTO_SUNSET = "auto_sunset"
    private const val KEY_BATTERY_SAVER = "battery_saver"

    fun getSavedThemeMode(context: Context): HudThemeMode {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedName = prefs.getString(KEY_THEME_MODE, HudThemeMode.DARK.name)
        return try {
            HudThemeMode.valueOf(savedName ?: HudThemeMode.DARK.name)
        } catch (_: Exception) {
            HudThemeMode.DARK
        }
    }

    fun isAutoSunsetEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_AUTO_SUNSET, false)
    }

    fun isBatterySaverEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_BATTERY_SAVER, false)
    }

    fun saveThemeSettings(
        context: Context,
        themeMode: HudThemeMode,
        autoSunset: Boolean,
        batterySaver: Boolean
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_THEME_MODE, themeMode.name)
            .putBoolean(KEY_AUTO_SUNSET, autoSunset)
            .putBoolean(KEY_BATTERY_SAVER, batterySaver)
            .apply()

        applyTheme(context)
    }

    fun applyTheme(context: Context) {
        val batterySaver = isBatterySaverEnabled(context)
        val autoSunset = isAutoSunsetEnabled(context)

        val targetNightMode = when {
            batterySaver -> AppCompatDelegate.MODE_NIGHT_YES
            autoSunset -> {
                if (SunsetCalculator.isNightTime(context)) {
                    AppCompatDelegate.MODE_NIGHT_YES
                } else {
                    AppCompatDelegate.MODE_NIGHT_NO
                }
            }
            else -> {
                val mode = getSavedThemeMode(context)
                if (mode == HudThemeMode.DARK) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
            }
        }

        if (AppCompatDelegate.getDefaultNightMode() != targetNightMode) {
            AppCompatDelegate.setDefaultNightMode(targetNightMode)
        }
    }
}
