package com.example.runtrack.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.example.runtrack.R
import com.example.runtrack.util.ThemeUtils

/**
 * [SCR-THEME-01] Interface & Battery Saver Settings Screen.
 */
class ThemeFragment : Fragment() {

    private lateinit var cardDark: View
    private lateinit var radioDark: TextView
    private lateinit var cardLight: View
    private lateinit var radioLight: TextView

    private lateinit var switchAutoSunset: SwitchCompat
    private lateinit var switchBatterySaver: SwitchCompat

    private var currentTheme = HudThemeMode.DARK

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_hud_theme, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initViews(view)
        loadPreferences()
        setupListeners(view)
        updateRadioUI()
    }

    private fun initViews(view: View) {
        cardDark = view.findViewById(R.id.card_theme_dark)
        radioDark = view.findViewById(R.id.radio_dark_indicator)
        cardLight = view.findViewById(R.id.card_theme_light)
        radioLight = view.findViewById(R.id.radio_light_indicator)

        switchAutoSunset = view.findViewById(R.id.switch_auto_sunset)
        switchBatterySaver = view.findViewById(R.id.switch_battery_saver)
    }

    private fun loadPreferences() {
        val context = requireContext()
        currentTheme = ThemeUtils.getSavedThemeMode(context)
        switchAutoSunset.isChecked = ThemeUtils.isAutoSunsetEnabled(context)
        switchBatterySaver.isChecked = ThemeUtils.isBatterySaverEnabled(context)
    }

    private fun setupListeners(view: View) {
        view.findViewById<View>(R.id.btnBack)?.setOnClickListener {
            parentFragmentManager.popBackStack()
        }

        cardDark.setOnClickListener {
            if (currentTheme != HudThemeMode.DARK) {
                currentTheme = HudThemeMode.DARK
                saveSettings()
            }
        }

        cardLight.setOnClickListener {
            if (currentTheme != HudThemeMode.LIGHT) {
                currentTheme = HudThemeMode.LIGHT
                saveSettings()
            }
        }

        switchAutoSunset.setOnCheckedChangeListener { _, _ ->
            saveSettings()
        }

        switchBatterySaver.setOnCheckedChangeListener { _, _ ->
            saveSettings()
        }
    }

    private fun saveSettings() {
        val context = context ?: return
        ThemeUtils.saveThemeSettings(
            context,
            currentTheme,
            switchAutoSunset.isChecked,
            switchBatterySaver.isChecked
        )
        updateRadioUI()
    }

    private fun updateRadioUI() {
        val context = context ?: return
        val activeColor = ContextCompat.getColor(context, R.color.kinetic_orange)
        val dimColor = ContextCompat.getColor(context, R.color.hud_text_dim)

        val isBatterySaver = switchBatterySaver.isChecked
        val effectiveTheme = if (isBatterySaver) HudThemeMode.DARK else currentTheme

        radioDark.text = if (effectiveTheme == HudThemeMode.DARK) "●" else "○"
        radioDark.setTextColor(if (effectiveTheme == HudThemeMode.DARK) activeColor else dimColor)

        radioLight.text = if (effectiveTheme == HudThemeMode.LIGHT) "●" else "○"
        radioLight.setTextColor(if (effectiveTheme == HudThemeMode.LIGHT) activeColor else dimColor)
    }
}
