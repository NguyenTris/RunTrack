package com.example.runtrack

import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.runtrack.network.ProfileSyncHelper
import com.example.runtrack.network.model.user.UserProfileDto
import com.example.runtrack.util.BiometricProfileHelper
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch

class BiometricCalibrationActivity : AppCompatActivity() {

    private var selectedGender: String = "NAM"

    private var btnGenderMale: MaterialButton? = null
    private var btnGenderFemale: MaterialButton? = null

    private var etAge: EditText? = null
    private var etHeight: EditText? = null
    private var etWeight: EditText? = null

    private var tvBmiValue: TextView? = null
    private var tvBmiStatusBadge: TextView? = null

    private var tvHrMaxDisplay: TextView? = null
    private var switchCustomHrmax: MaterialSwitch? = null
    private var etCustomHrmax: EditText? = null

    private var tvZ1Range: TextView? = null
    private var tvZ2Range: TextView? = null
    private var tvZ3Range: TextView? = null
    private var tvZ4Range: TextView? = null
    private var tvZ5Range: TextView? = null

    private var isSelfUpdating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_biometric_calibration)

        val root = findViewById<View>(R.id.root_biometric_calibration)
        root?.let {
            ViewCompat.setOnApplyWindowInsetsListener(it) { _, insets ->
                val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                it.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
                insets
            }
        }

        findViewById<ImageView>(R.id.btn_back_biometric)?.setOnClickListener { finish() }

        btnGenderMale = findViewById(R.id.btn_gender_male)
        btnGenderFemale = findViewById(R.id.btn_gender_female)

        etAge = findViewById(R.id.et_bio_age)
        etHeight = findViewById(R.id.et_bio_height)
        etWeight = findViewById(R.id.et_bio_weight)

        tvBmiValue = findViewById(R.id.tv_bmi_value_display)
        tvBmiStatusBadge = findViewById(R.id.tv_bmi_status_badge)

        tvHrMaxDisplay = findViewById(R.id.tv_hrmax_display)
        switchCustomHrmax = findViewById(R.id.switch_custom_hrmax)
        etCustomHrmax = findViewById(R.id.et_custom_hrmax)

        tvZ1Range = findViewById(R.id.tv_z1_range)
        tvZ2Range = findViewById(R.id.tv_z2_range)
        tvZ3Range = findViewById(R.id.tv_z3_range)
        tvZ4Range = findViewById(R.id.tv_z4_range)
        tvZ5Range = findViewById(R.id.tv_z5_range)

        setupGenderToggle()
        setupTextWatchers()
        setupSwitchListener()

        findViewById<View>(R.id.btn_save_biometrics)?.setOnClickListener {
            saveBiometricsConfig()
        }

        loadSavedBiometrics()
        fetchProfileFromServer()
    }

    private fun setupGenderToggle() {
        btnGenderMale?.setOnClickListener {
            updateGenderSelection("NAM")
            recalculateMetrics()
        }
        btnGenderFemale?.setOnClickListener {
            updateGenderSelection("NỮ")
            recalculateMetrics()
        }
    }

    private fun updateGenderSelection(gender: String) {
        selectedGender = gender
        if (gender == "NAM") {
            btnGenderMale?.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.kinetic_orange))
            btnGenderMale?.setTextColor(ContextCompat.getColor(this, R.color.bg_dark))

            btnGenderFemale?.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.tab_inactive_bg))
            btnGenderFemale?.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
        } else {
            btnGenderFemale?.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.kinetic_orange))
            btnGenderFemale?.setTextColor(ContextCompat.getColor(this, R.color.bg_dark))

            btnGenderMale?.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.tab_inactive_bg))
            btnGenderMale?.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
        }
    }

    private fun setupSwitchListener() {
        switchCustomHrmax?.setOnCheckedChangeListener { _, isChecked ->
            etCustomHrmax?.visibility = if (isChecked) View.VISIBLE else View.GONE
            recalculateMetrics()
        }
    }

    private fun setupTextWatchers() {
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (!isSelfUpdating) {
                    recalculateMetrics()
                }
            }
        }

        etAge?.addTextChangedListener(watcher)
        etHeight?.addTextChangedListener(watcher)
        etWeight?.addTextChangedListener(watcher)
        etCustomHrmax?.addTextChangedListener(watcher)
    }

    private fun loadSavedBiometrics() {
        isSelfUpdating = true
        selectedGender = BiometricProfileHelper.getSavedGender(this)
        updateGenderSelection(selectedGender)

        val age = BiometricProfileHelper.getSavedAge(this)
        val height = BiometricProfileHelper.getSavedHeight(this)
        val weight = BiometricProfileHelper.getSavedWeight(this)
        val useCustomHrmax = BiometricProfileHelper.getSavedUseCustomHrmax(this)
        val customHrmax = BiometricProfileHelper.getSavedCustomHrmax(this)

        etAge?.setText(age.toString())
        etHeight?.setText(if (height % 1.0 == 0.0) height.toInt().toString() else String.format(java.util.Locale.US, "%.1f", height))
        etWeight?.setText(if (weight % 1.0 == 0.0) weight.toInt().toString() else String.format(java.util.Locale.US, "%.1f", weight))

        switchCustomHrmax?.isChecked = useCustomHrmax
        etCustomHrmax?.visibility = if (useCustomHrmax) View.VISIBLE else View.GONE
        etCustomHrmax?.setText(customHrmax.toString())

        isSelfUpdating = false
        recalculateMetrics()
    }

    private fun fetchProfileFromServer() {
        ProfileSyncHelper.fetchProfile(this, object : ProfileSyncHelper.ProfileCallback {
            override fun onSuccess(profile: UserProfileDto) {
                if (isFinishing) return
                isSelfUpdating = true
                profile.weight?.let {
                    etWeight?.setText(if (it % 1.0 == 0.0) it.toInt().toString() else String.format(java.util.Locale.US, "%.1f", it))
                }
                profile.height?.let {
                    etHeight?.setText(if (it % 1.0 == 0.0) it.toInt().toString() else String.format(java.util.Locale.US, "%.1f", it))
                }
                isSelfUpdating = false
                recalculateMetrics()
            }

            override fun onError(message: String) {}
        })
    }

    private fun recalculateMetrics() {
        val age = etAge?.text?.toString()?.toIntOrNull() ?: 25
        val height = etHeight?.text?.toString()?.toDoubleOrNull() ?: 175.0
        val weight = etWeight?.text?.toString()?.toDoubleOrNull() ?: 68.0

        val useCustomHrmax = switchCustomHrmax?.isChecked == true
        val customHrmax = etCustomHrmax?.text?.toString()?.toIntOrNull() ?: 195

        val analysis = BiometricProfileHelper.calculateBiometrics(
            weightKg = weight,
            heightCm = height,
            age = age,
            useCustomHrmax = useCustomHrmax,
            customHrmax = customHrmax
        )

        tvBmiValue?.text = analysis.bmiFormatted
        tvBmiStatusBadge?.text = analysis.bmiStatus

        val bgRes = when (analysis.bmiStatus) {
            "Thiếu cân" -> R.drawable.bg_status_badge_cyan
            "Bình thường" -> R.drawable.bg_status_badge_green
            "Thừa cân" -> R.drawable.bg_status_badge_orange
            else -> R.drawable.hud_card_alert
        }
        tvBmiStatusBadge?.setBackgroundResource(bgRes)

        tvHrMaxDisplay?.text = "HRmax: ${analysis.hrMax} BPM"

        if (analysis.hrZones.size >= 5) {
            tvZ1Range?.text = analysis.hrZones[0].bpmRangeFormatted
            tvZ2Range?.text = analysis.hrZones[1].bpmRangeFormatted
            tvZ3Range?.text = analysis.hrZones[2].bpmRangeFormatted
            tvZ4Range?.text = analysis.hrZones[3].bpmRangeFormatted
            tvZ5Range?.text = analysis.hrZones[4].bpmRangeFormatted
        }
    }

    private fun saveBiometricsConfig() {
        val age = etAge?.text?.toString()?.toIntOrNull()
        val height = etHeight?.text?.toString()?.toDoubleOrNull()
        val weight = etWeight?.text?.toString()?.toDoubleOrNull()

        if (age == null || age <= 0 || height == null || height <= 0 || weight == null || weight <= 0) {
            Toast.makeText(this, "Vui lòng nhập đầy đủ Tuổi, Chiều cao và Cân nặng hợp lệ", Toast.LENGTH_SHORT).show()
            return
        }

        val useCustomHrmax = switchCustomHrmax?.isChecked == true
        val customHrmax = etCustomHrmax?.text?.toString()?.toIntOrNull() ?: (220 - age)

        BiometricProfileHelper.saveBiometrics(
            context = this,
            gender = selectedGender,
            age = age,
            heightCm = height,
            weightKg = weight,
            useCustomHrmax = useCustomHrmax,
            customHrmax = customHrmax
        )

        // Sync with backend asynchronously
        ProfileSyncHelper.updateProfile(this, height, weight, null, object : ProfileSyncHelper.ProfileCallback {
            override fun onSuccess(profile: UserProfileDto) {}
            override fun onError(message: String) {}
        })

        Toast.makeText(this, "Đã lưu hiệu chuẩn sinh trắc thành công!", Toast.LENGTH_SHORT).show()
        finish()
    }
}
