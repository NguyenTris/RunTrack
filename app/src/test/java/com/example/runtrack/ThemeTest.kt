package com.example.runtrack

import com.example.runtrack.settings.HudThemeMode
import com.example.runtrack.settings.ThemeConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {

    @Test
    fun testDefaultThemeConfiguration() {
        val config = ThemeConfig()
        assertEquals(HudThemeMode.DARK, config.themeMode)
        assertFalse(config.autoSwitchSunset)
        assertFalse(config.batterySaver)
    }

    @Test
    fun testThemeModeTransitions() {
        val config = ThemeConfig()

        config.themeMode = HudThemeMode.LIGHT
        assertEquals(HudThemeMode.LIGHT, config.themeMode)

        config.themeMode = HudThemeMode.DARK
        assertEquals(HudThemeMode.DARK, config.themeMode)
    }

    @Test
    fun testAdaptiveDisplayToggles() {
        val config = ThemeConfig(
            themeMode = HudThemeMode.LIGHT,
            autoSwitchSunset = true,
            batterySaver = true
        )

        assertTrue(config.autoSwitchSunset)
        assertTrue(config.batterySaver)
    }

    @Test
    fun testThemeParsingFallback() {
        val validTheme = try {
            HudThemeMode.valueOf("LIGHT")
        } catch (_: Exception) {
            HudThemeMode.DARK
        }
        assertEquals(HudThemeMode.LIGHT, validTheme)

        val invalidTheme = try {
            HudThemeMode.valueOf("INVALID_THEME")
        } catch (_: Exception) {
            HudThemeMode.DARK
        }
        assertEquals(HudThemeMode.DARK, invalidTheme)
    }
}
