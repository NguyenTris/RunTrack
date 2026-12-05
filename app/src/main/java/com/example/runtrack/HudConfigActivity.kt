package com.example.runtrack

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.runtrack.util.HudConfigManager
import com.example.runtrack.util.HudMetricType
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch

class HudConfigActivity : AppCompatActivity() {

    private val selectedMetrics: MutableList<HudMetricType> = mutableListOf()

    private var tvSelectedCount: TextView? = null

    private var cardDuration: MaterialCardView? = null
    private var chkDuration: ImageView? = null

    private var cardPace: MaterialCardView? = null
    private var chkPace: ImageView? = null

    private var cardSpeed: MaterialCardView? = null
    private var chkSpeed: ImageView? = null

    private var cardCalories: MaterialCardView? = null
    private var chkCalories: ImageView? = null

    private var cardHeartRate: MaterialCardView? = null
    private var chkHeartRate: ImageView? = null

    // Preview HUD sub boxes
    private var tvPrevLbl1: TextView? = null; private var tvPrevVal1: TextView? = null; private var tvPrevSub1: TextView? = null
    private var tvPrevLbl2: TextView? = null; private var tvPrevVal2: TextView? = null; private var tvPrevSub2: TextView? = null
    private var tvPrevLbl3: TextView? = null; private var tvPrevVal3: TextView? = null; private var tvPrevSub3: TextView? = null

    private var switchKeepScreenOn: MaterialSwitch? = null
    private var switchVibrate1Km: MaterialSwitch? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_hud_config)

        val root = findViewById<View>(R.id.root_hud_config)
        root?.let {
            ViewCompat.setOnApplyWindowInsetsListener(it) { _, insets ->
                val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                it.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
                insets
            }
        }

        findViewById<ImageView>(R.id.btn_back_hud_config)?.setOnClickListener { finish() }

        tvSelectedCount = findViewById(R.id.tv_selected_count)

        cardDuration = findViewById(R.id.card_metric_duration)
        chkDuration = findViewById(R.id.chk_m1)

        cardPace = findViewById(R.id.card_metric_pace)
        chkPace = findViewById(R.id.chk_m2)

        cardSpeed = findViewById(R.id.card_metric_speed)
        chkSpeed = findViewById(R.id.chk_m3)

        cardCalories = findViewById(R.id.card_metric_calories)
        chkCalories = findViewById(R.id.chk_m4)

        cardHeartRate = findViewById(R.id.card_metric_heart_rate)
        chkHeartRate = findViewById(R.id.chk_m5)

        tvPrevLbl1 = findViewById(R.id.tv_prev_lbl_1)
        tvPrevVal1 = findViewById(R.id.tv_prev_val_1)
        tvPrevSub1 = findViewById(R.id.tv_prev_sub_1)

        tvPrevLbl2 = findViewById(R.id.tv_prev_lbl_2)
        tvPrevVal2 = findViewById(R.id.tv_prev_val_2)
        tvPrevSub2 = findViewById(R.id.tv_prev_sub_2)

        tvPrevLbl3 = findViewById(R.id.tv_prev_lbl_3)
        tvPrevVal3 = findViewById(R.id.tv_prev_val_3)
        tvPrevSub3 = findViewById(R.id.tv_prev_sub_3)

        switchKeepScreenOn = findViewById(R.id.switch_keep_screen_on)
        switchVibrate1Km = findViewById(R.id.switch_vibrate_1km)

        setupClickListeners()
        loadSavedConfig()
    }

    private fun setupClickListeners() {
        cardDuration?.setOnClickListener { toggleMetric(HudMetricType.DURATION) }
        cardPace?.setOnClickListener { toggleMetric(HudMetricType.PACE) }
        cardSpeed?.setOnClickListener { toggleMetric(HudMetricType.SPEED) }
        cardCalories?.setOnClickListener { toggleMetric(HudMetricType.CALORIES) }
        cardHeartRate?.setOnClickListener { toggleMetric(HudMetricType.HEART_RATE) }

        findViewById<View>(R.id.btn_save_hud_config)?.setOnClickListener { saveConfig() }
    }

    private fun loadSavedConfig() {
        val saved = HudConfigManager.getSavedMetrics(this)
        selectedMetrics.clear()
        selectedMetrics.addAll(saved)

        switchKeepScreenOn?.isChecked = HudConfigManager.getKeepScreenOn(this)
        switchVibrate1Km?.isChecked = HudConfigManager.getVibrateEvery1Km(this)

        updateUiState()
    }

    private fun toggleMetric(type: HudMetricType) {
        if (selectedMetrics.contains(type)) {
            if (selectedMetrics.size <= 3) {
                Toast.makeText(this, "Cần chọn đúng 3 thông số hiển thị HUD", Toast.LENGTH_SHORT).show()
                return
            }
            selectedMetrics.remove(type)
        } else {
            if (selectedMetrics.size >= 3) {
                // Shift off the first metric so we always keep exactly 3 selected
                selectedMetrics.removeAt(0)
            }
            selectedMetrics.add(type)
        }
        updateUiState()
    }

    private fun updateUiState() {
        tvSelectedCount?.text = "${selectedMetrics.size}/3 ĐÃ CHỌN"

        bindCardState(cardDuration, chkDuration, selectedMetrics.contains(HudMetricType.DURATION))
        bindCardState(cardPace, chkPace, selectedMetrics.contains(HudMetricType.PACE))
        bindCardState(cardSpeed, chkSpeed, selectedMetrics.contains(HudMetricType.SPEED))
        bindCardState(cardCalories, chkCalories, selectedMetrics.contains(HudMetricType.CALORIES))
        bindCardState(cardHeartRate, chkHeartRate, selectedMetrics.contains(HudMetricType.HEART_RATE))

        updatePreviewHud()
    }

    private fun bindCardState(card: MaterialCardView?, chk: ImageView?, isSelected: Boolean) {
        if (card == null || chk == null) return
        val orange = ContextCompat.getColor(this, R.color.kinetic_orange)
        val strokeDark = ContextCompat.getColor(this, R.color.card_stroke_dark)

        if (isSelected) {
            card.strokeColor = orange
            card.strokeWidth = (2 * resources.displayMetrics.density).toInt()
            chk.visibility = View.VISIBLE
        } else {
            card.strokeColor = strokeDark
            card.strokeWidth = (1 * resources.displayMetrics.density).toInt()
            chk.visibility = View.GONE
        }
    }

    private fun updatePreviewHud() {
        if (selectedMetrics.size >= 1) bindPreviewBox(tvPrevLbl1, tvPrevVal1, tvPrevSub1, selectedMetrics[0])
        if (selectedMetrics.size >= 2) bindPreviewBox(tvPrevLbl2, tvPrevVal2, tvPrevSub2, selectedMetrics[1])
        if (selectedMetrics.size >= 3) bindPreviewBox(tvPrevLbl3, tvPrevVal3, tvPrevSub3, selectedMetrics[2])
    }

    private fun bindPreviewBox(tvLbl: TextView?, tvVal: TextView?, tvSub: TextView?, type: HudMetricType) {
        tvLbl?.text = type.name
        tvVal?.text = type.defaultSampleValue
        tvSub?.text = type.unitLabel
    }

    private fun saveConfig() {
        if (selectedMetrics.size != 3) {
            Toast.makeText(this, "Vui lòng chọn đủ 3 chỉ số hiển thị HUD", Toast.LENGTH_SHORT).show()
            return
        }

        HudConfigManager.saveMetrics(this, selectedMetrics)
        HudConfigManager.saveKeepScreenOn(this, switchKeepScreenOn?.isChecked == true)
        HudConfigManager.saveVibrateEvery1Km(this, switchVibrate1Km?.isChecked == true)

        Toast.makeText(this, "Đã lưu cấu hình HUD thành công!", Toast.LENGTH_SHORT).show()
        finish()
    }
}
