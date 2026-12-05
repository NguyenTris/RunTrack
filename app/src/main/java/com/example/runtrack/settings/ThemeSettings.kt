package com.example.runtrack.settings

enum class HudThemeMode {
    DARK,
    LIGHT
}

data class ThemeConfig(
    var themeMode: HudThemeMode = HudThemeMode.DARK,
    var autoSwitchSunset: Boolean = false,
    var batterySaver: Boolean = false
)
