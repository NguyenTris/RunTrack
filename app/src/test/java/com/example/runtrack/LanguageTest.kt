package com.example.runtrack

import com.example.runtrack.settings.AppLanguage
import com.example.runtrack.settings.HudFontScale
import com.example.runtrack.settings.LanguageFontConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageTest {

    @Test
    fun testDefaultLanguageConfiguration() {
        val config = LanguageFontConfig()
        assertEquals(AppLanguage.VIETNAMESE, config.language)
        assertEquals(HudFontScale.STANDARD, config.fontScale)
    }

    @Test
    fun testLanguageTransitions() {
        val config = LanguageFontConfig()

        config.language = AppLanguage.ENGLISH
        assertEquals(AppLanguage.ENGLISH, config.language)
        assertEquals("en", config.language.code)

        config.language = AppLanguage.VIETNAMESE
        assertEquals(AppLanguage.VIETNAMESE, config.language)
        assertEquals("vi", config.language.code)
    }

    @Test
    fun testFontScaleTransitions() {
        val config = LanguageFontConfig()

        config.fontScale = HudFontScale.SMALL
        assertEquals(HudFontScale.SMALL, config.fontScale)
        assertEquals(0.85f, config.fontScale.scale, 0.001f)

        config.fontScale = HudFontScale.LARGE
        assertEquals(HudFontScale.LARGE, config.fontScale)
        assertEquals(1.15f, config.fontScale.scale, 0.001f)

        config.fontScale = HudFontScale.EXTRA_LARGE
        assertEquals(HudFontScale.EXTRA_LARGE, config.fontScale)
        assertEquals(1.30f, config.fontScale.scale, 0.001f)

        config.fontScale = HudFontScale.STANDARD
        assertEquals(HudFontScale.STANDARD, config.fontScale)
        assertEquals(1.0f, config.fontScale.scale, 0.001f)
    }

    @Test
    fun testEnumFallbackParsing() {
        val validLang = try {
            AppLanguage.valueOf("ENGLISH")
        } catch (_: Exception) {
            AppLanguage.VIETNAMESE
        }
        assertEquals(AppLanguage.ENGLISH, validLang)

        val invalidLang = try {
            AppLanguage.valueOf("JAPANESE")
        } catch (_: Exception) {
            AppLanguage.VIETNAMESE
        }
        assertEquals(AppLanguage.VIETNAMESE, invalidLang)

        val validScale = try {
            HudFontScale.valueOf("SMALL")
        } catch (_: Exception) {
            HudFontScale.STANDARD
        }
        assertEquals(HudFontScale.SMALL, validScale)

        val invalidScale = try {
            HudFontScale.valueOf("UNKNOWN_SCALE")
        } catch (_: Exception) {
            HudFontScale.STANDARD
        }
        assertEquals(HudFontScale.STANDARD, invalidScale)
    }
}
