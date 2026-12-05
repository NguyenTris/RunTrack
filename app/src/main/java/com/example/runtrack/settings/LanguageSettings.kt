package com.example.runtrack.settings

enum class AppLanguage(val code: String) {
    VIETNAMESE("vi"),
    ENGLISH("en")
}

enum class HudFontScale(val scale: Float) {
    SMALL(0.85f),
    STANDARD(1.0f),
    LARGE(1.15f),
    EXTRA_LARGE(1.30f)
}

data class LanguageFontConfig(
    var language: AppLanguage = AppLanguage.VIETNAMESE,
    var fontScale: HudFontScale = HudFontScale.STANDARD
)
