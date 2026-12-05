package com.example.runtrack

import android.content.Context
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton

/**
 * [SCR-02] Notifications & Measurement Settings Fragment.
 * Replaces old RunPreferencesFragment. All changes auto-save immediately to SharedPreferences.
 */
class RunPreferencesFragment : Fragment() {

    companion object {
        const val PREFS_NAME = "runtrack_run_preferences"

        const val KEY_AUDIO_CUES_ENABLED = "audio_cues_enabled"
        const val KEY_AUDIO_CUES_INTERVAL = "audio_cues_interval"
        const val KEY_AUDIO_CUES_INTERVAL_TYPE = "audio_cues_interval_type"

        const val KEY_GPS_ACCURACY_MODE = "gps_accuracy_mode"
        const val KEY_AUTO_PAUSE_ENABLED = "auto_pause_enabled"
        const val KEY_UNIT_SYSTEM = "unit_system"

        const val MODE_GPS_SAVER = "BATTERY_SAVER"
        const val MODE_GPS_STANDARD = "BALANCED_STREET"
        const val MODE_GPS_HIGH = "HIGH_PRECISION_ART"

        const val UNIT_METRIC = "METRIC"
        const val UNIT_IMPERIAL = "IMPERIAL"

        const val INTERVAL_TYPE_05KM = "PRESET_05KM"
        const val INTERVAL_TYPE_1KM = "PRESET_1KM"
        const val INTERVAL_TYPE_2KM = "PRESET_2KM"
        const val INTERVAL_TYPE_CUSTOM = "CUSTOM"
    }

    private lateinit var switchAudioCues: SwitchCompat
    private lateinit var dividerAudioCues: View
    private lateinit var layoutAudioIntervalOptions: View

    private lateinit var btnInterval05km: MaterialButton
    private lateinit var btnInterval1km: MaterialButton
    private lateinit var btnInterval2km: MaterialButton
    private lateinit var btnIntervalCustom: MaterialButton

    private lateinit var layoutCustomIntervalInput: View
    private lateinit var etCustomIntervalValue: EditText
    private lateinit var tvCustomUnitSuffix: TextView

    private lateinit var cardGpsSaver: View
    private lateinit var radioGpsSaver: TextView
    private lateinit var tvGpsSaverTitle: TextView

    private lateinit var cardGpsStandard: View
    private lateinit var radioGpsStandard: TextView
    private lateinit var tvGpsStandardTitle: TextView

    private lateinit var cardGpsHigh: View
    private lateinit var radioGpsHigh: TextView
    private lateinit var tvGpsHighTitle: TextView

    private lateinit var switchAutoPause: SwitchCompat

    private lateinit var cardUnitMetric: View
    private lateinit var radioUnitMetric: TextView
    private lateinit var tvUnitMetricTitle: TextView

    private lateinit var cardUnitImperial: View
    private lateinit var radioUnitImperial: TextView
    private lateinit var tvUnitImperialTitle: TextView

    private var currentIntervalType = INTERVAL_TYPE_1KM
    private var currentIntervalValue = "1.0"

    private var currentGpsMode = MODE_GPS_STANDARD
    private var currentUnitSystem = UNIT_METRIC

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_hud_run_preferences, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        initViews(view)
        loadPreferences()
        setupListeners()
    }

    private fun initViews(view: View) {
        switchAudioCues = view.findViewById(R.id.switchAudioCues)
        dividerAudioCues = view.findViewById(R.id.dividerAudioCues)
        layoutAudioIntervalOptions = view.findViewById(R.id.layoutAudioIntervalOptions)

        btnInterval05km = view.findViewById(R.id.btnInterval05km)
        btnInterval1km = view.findViewById(R.id.btnInterval1km)
        btnInterval2km = view.findViewById(R.id.btnInterval2km)
        btnIntervalCustom = view.findViewById(R.id.btnIntervalCustom)

        layoutCustomIntervalInput = view.findViewById(R.id.layoutCustomIntervalInput)
        etCustomIntervalValue = view.findViewById(R.id.etCustomIntervalValue)
        tvCustomUnitSuffix = view.findViewById(R.id.tvCustomUnitSuffix)

        cardGpsSaver = view.findViewById(R.id.cardGpsSaver)
        radioGpsSaver = view.findViewById(R.id.radioGpsSaver)
        tvGpsSaverTitle = view.findViewById(R.id.tvGpsSaverTitle)

        cardGpsStandard = view.findViewById(R.id.cardGpsStandard)
        radioGpsStandard = view.findViewById(R.id.radioGpsStandard)
        tvGpsStandardTitle = view.findViewById(R.id.tvGpsStandardTitle)

        cardGpsHigh = view.findViewById(R.id.cardGpsHigh)
        radioGpsHigh = view.findViewById(R.id.radioGpsHigh)
        tvGpsHighTitle = view.findViewById(R.id.tvGpsHighTitle)

        switchAutoPause = view.findViewById(R.id.switchAutoPause)

        cardUnitMetric = view.findViewById(R.id.cardUnitMetric)
        radioUnitMetric = view.findViewById(R.id.radioUnitMetric)
        tvUnitMetricTitle = view.findViewById(R.id.tvUnitMetricTitle)

        cardUnitImperial = view.findViewById(R.id.cardUnitImperial)
        radioUnitImperial = view.findViewById(R.id.radioUnitImperial)
        tvUnitImperialTitle = view.findViewById(R.id.tvUnitImperialTitle)
    }

    private fun loadPreferences() {
        val ctx = context ?: return
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        val audioEnabled = prefs.getBoolean(KEY_AUDIO_CUES_ENABLED, true)
        switchAudioCues.isChecked = audioEnabled
        updateAudioCuesVisibility(audioEnabled)

        currentIntervalType = prefs.getString(KEY_AUDIO_CUES_INTERVAL_TYPE, INTERVAL_TYPE_1KM) ?: INTERVAL_TYPE_1KM
        currentIntervalValue = prefs.getString(KEY_AUDIO_CUES_INTERVAL, "1.0") ?: "1.0"
        updateIntervalButtonsUI()

        if (currentIntervalType == INTERVAL_TYPE_CUSTOM) {
            etCustomIntervalValue.setText(currentIntervalValue)
        }

        currentGpsMode = prefs.getString(KEY_GPS_ACCURACY_MODE, MODE_GPS_STANDARD) ?: MODE_GPS_STANDARD
        updateGpsModeUI()

        switchAutoPause.isChecked = prefs.getBoolean(KEY_AUTO_PAUSE_ENABLED, true)

        currentUnitSystem = prefs.getString(KEY_UNIT_SYSTEM, UNIT_METRIC) ?: UNIT_METRIC
        updateUnitSystemUI()
    }

    private fun setupListeners() {
        view?.findViewById<ImageView>(R.id.btnBack)?.setOnClickListener {
            parentFragmentManager.popBackStack()
        }

        switchAudioCues.setOnCheckedChangeListener { _, isChecked ->
            updateAudioCuesVisibility(isChecked)
            savePreference(KEY_AUDIO_CUES_ENABLED, isChecked)
        }

        btnInterval05km.setOnClickListener {
            selectInterval(INTERVAL_TYPE_05KM, "0.5")
        }

        btnInterval1km.setOnClickListener {
            selectInterval(INTERVAL_TYPE_1KM, "1.0")
        }

        btnInterval2km.setOnClickListener {
            selectInterval(INTERVAL_TYPE_2KM, "2.0")
        }

        btnIntervalCustom.setOnClickListener {
            val inputVal = etCustomIntervalValue.text.toString().trim()
            val finalVal = if (inputVal.isNotBlank()) inputVal else "1.5"
            selectInterval(INTERVAL_TYPE_CUSTOM, finalVal)
        }

        etCustomIntervalValue.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (currentIntervalType == INTERVAL_TYPE_CUSTOM) {
                    val input = s?.toString()?.trim().orEmpty()
                    if (input.isNotBlank() && input.toDoubleOrNull() != null && input.toDouble() > 0) {
                        currentIntervalValue = input
                        savePreference(KEY_AUDIO_CUES_INTERVAL, currentIntervalValue)
                    }
                }
            }
        })

        cardGpsSaver.setOnClickListener {
            currentGpsMode = MODE_GPS_SAVER
            updateGpsModeUI()
            savePreference(KEY_GPS_ACCURACY_MODE, currentGpsMode)
            syncGpsSettings(currentGpsMode)
        }

        cardGpsStandard.setOnClickListener {
            currentGpsMode = MODE_GPS_STANDARD
            updateGpsModeUI()
            savePreference(KEY_GPS_ACCURACY_MODE, currentGpsMode)
            syncGpsSettings(currentGpsMode)
        }

        cardGpsHigh.setOnClickListener {
            currentGpsMode = MODE_GPS_HIGH
            updateGpsModeUI()
            savePreference(KEY_GPS_ACCURACY_MODE, currentGpsMode)
            syncGpsSettings(currentGpsMode)
        }

        switchAutoPause.setOnCheckedChangeListener { _, isChecked ->
            savePreference(KEY_AUTO_PAUSE_ENABLED, isChecked)
        }

        cardUnitMetric.setOnClickListener {
            currentUnitSystem = UNIT_METRIC
            updateUnitSystemUI()
            savePreference(KEY_UNIT_SYSTEM, currentUnitSystem)
            syncUnitSettings(currentUnitSystem)
        }

        cardUnitImperial.setOnClickListener {
            currentUnitSystem = UNIT_IMPERIAL
            updateUnitSystemUI()
            savePreference(KEY_UNIT_SYSTEM, currentUnitSystem)
            syncUnitSettings(currentUnitSystem)
        }
    }

    private fun updateAudioCuesVisibility(enabled: Boolean) {
        val vis = if (enabled) View.VISIBLE else View.GONE
        dividerAudioCues.visibility = vis
        layoutAudioIntervalOptions.visibility = vis
    }

    private fun selectInterval(type: String, value: String) {
        currentIntervalType = type
        currentIntervalValue = value
        updateIntervalButtonsUI()

        savePreference(KEY_AUDIO_CUES_INTERVAL_TYPE, currentIntervalType)
        savePreference(KEY_AUDIO_CUES_INTERVAL, currentIntervalValue)
    }

    private fun updateIntervalButtonsUI() {
        val activeOrange = ContextCompat.getColor(requireContext(), R.color.text_accent_orange)
        val bgCardSub = ContextCompat.getColor(requireContext(), R.color.bg_card_sub)
        val textPrimary = ContextCompat.getColor(requireContext(), R.color.text_primary)
        val strokeSubtle = ContextCompat.getColor(requireContext(), R.color.stroke_subtle)

        fun styleBtn(btn: MaterialButton, isActive: Boolean) {
            if (isActive) {
                btn.setBackgroundColor(activeOrange)
                btn.setTextColor(ContextCompat.getColor(requireContext(), R.color.white))
                btn.strokeWidth = 0
            } else {
                btn.setBackgroundColor(bgCardSub)
                btn.setTextColor(textPrimary)
                btn.strokeColor = android.content.res.ColorStateList.valueOf(strokeSubtle)
                btn.strokeWidth = 1
            }
        }

        styleBtn(btnInterval05km, currentIntervalType == INTERVAL_TYPE_05KM)
        styleBtn(btnInterval1km, currentIntervalType == INTERVAL_TYPE_1KM)
        styleBtn(btnInterval2km, currentIntervalType == INTERVAL_TYPE_2KM)
        styleBtn(btnIntervalCustom, currentIntervalType == INTERVAL_TYPE_CUSTOM)

        if (currentIntervalType == INTERVAL_TYPE_CUSTOM) {
            layoutCustomIntervalInput.visibility = View.VISIBLE
        } else {
            layoutCustomIntervalInput.visibility = View.GONE
        }
    }

    private fun updateGpsModeUI() {
        val activeOrange = ContextCompat.getColor(requireContext(), R.color.text_accent_orange)
        val secondaryText = ContextCompat.getColor(requireContext(), R.color.text_secondary)
        val primaryText = ContextCompat.getColor(requireContext(), R.color.text_primary)

        fun setRowUI(radio: TextView, title: TextView, isActive: Boolean) {
            radio.text = if (isActive) "●" else "○"
            radio.setTextColor(if (isActive) activeOrange else secondaryText)
            title.setTextColor(if (isActive) activeOrange else primaryText)
        }

        setRowUI(radioGpsSaver, tvGpsSaverTitle, currentGpsMode == MODE_GPS_SAVER)
        setRowUI(radioGpsStandard, tvGpsStandardTitle, currentGpsMode == MODE_GPS_STANDARD)
        setRowUI(radioGpsHigh, tvGpsHighTitle, currentGpsMode == MODE_GPS_HIGH)
    }

    private fun updateUnitSystemUI() {
        val activeOrange = ContextCompat.getColor(requireContext(), R.color.text_accent_orange)
        val secondaryText = ContextCompat.getColor(requireContext(), R.color.text_secondary)
        val primaryText = ContextCompat.getColor(requireContext(), R.color.text_primary)

        val isMetric = currentUnitSystem == UNIT_METRIC

        radioUnitMetric.text = if (isMetric) "●" else "○"
        radioUnitMetric.setTextColor(if (isMetric) activeOrange else secondaryText)
        tvUnitMetricTitle.setTextColor(if (isMetric) activeOrange else primaryText)

        radioUnitImperial.text = if (!isMetric) "●" else "○"
        radioUnitImperial.setTextColor(if (!isMetric) activeOrange else secondaryText)
        tvUnitImperialTitle.setTextColor(if (!isMetric) activeOrange else primaryText)

        tvCustomUnitSuffix.text = if (isMetric) "km" else "mi"
    }

    private fun savePreference(key: String, value: Any) {
        val ctx = context ?: return
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        when (value) {
            is Boolean -> editor.putBoolean(key, value)
            is String -> editor.putString(key, value)
            is Int -> editor.putInt(key, value)
            is Float -> editor.putFloat(key, value)
        }
        editor.apply()
    }

    private fun syncGpsSettings(mode: String) {
        val ctx = context ?: return
        val prefs = ctx.getSharedPreferences("runtrack_gps_settings", Context.MODE_PRIVATE)
        prefs.edit().putString("sampling_mode", mode).apply()
    }

    private fun syncUnitSettings(unitSystem: String) {
        val ctx = context ?: return
        val prefs = ctx.getSharedPreferences("runtrack_units_settings", Context.MODE_PRIVATE)
        prefs.edit().putString("unit_system", unitSystem).apply()
    }
}
