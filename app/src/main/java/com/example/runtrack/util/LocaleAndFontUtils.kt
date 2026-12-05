package com.example.runtrack.util

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.example.runtrack.settings.AppLanguage
import com.example.runtrack.settings.HudFontScale
import java.util.Locale

object LocaleAndFontUtils {
    private const val PREFS_NAME = "runtrack_language_settings"
    private const val KEY_LANGUAGE = "language"
    private const val KEY_FONT_SCALE = "font_scale"

    fun getSavedLanguage(context: Context): AppLanguage {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedLang = prefs.getString(KEY_LANGUAGE, AppLanguage.VIETNAMESE.name)
        return try {
            AppLanguage.valueOf(savedLang ?: AppLanguage.VIETNAMESE.name)
        } catch (_: Exception) {
            AppLanguage.VIETNAMESE
        }
    }

    fun saveLanguage(context: Context, language: AppLanguage) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_LANGUAGE, language.name).apply()
        val appLocales = LocaleListCompat.forLanguageTags(language.code)
        AppCompatDelegate.setApplicationLocales(appLocales)
    }

    fun getSavedFontScale(context: Context): HudFontScale {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedScale = prefs.getString(KEY_FONT_SCALE, HudFontScale.STANDARD.name)
        return try {
            HudFontScale.valueOf(savedScale ?: HudFontScale.STANDARD.name)
        } catch (_: Exception) {
            HudFontScale.STANDARD
        }
    }

    fun saveFontScale(context: Context, fontScale: HudFontScale) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_FONT_SCALE, fontScale.name).apply()
    }

    fun applyContext(context: Context): Context {
        val language = getSavedLanguage(context)
        val fontScale = getSavedFontScale(context)

        val locale = Locale(language.code)
        Locale.setDefault(locale)

        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        config.fontScale = fontScale.scale

        return context.createConfigurationContext(config)
    }
}
