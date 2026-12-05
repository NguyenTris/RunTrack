package com.example.runtrack

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.example.runtrack.network.ApiClient
import com.example.runtrack.util.DailyDistance
import com.example.runtrack.util.TelemetryStatsHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class TelemetryAnalyticsActivity : AppCompatActivity() {

    private var tvDistance: TextView? = null
    private var tvDuration: TextView? = null
    private var tvRuns: TextView? = null
    private var tvCalories: TextView? = null

    private var tvChangeBadge: TextView? = null
    private var tvChangeSubtitle: TextView? = null

    private var layoutBars: LinearLayout? = null
    private var tvAvgPace: TextView? = null
    private var tvAvgSpeed: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_telemetry_analytics)

        val root = findViewById<View>(R.id.root_telemetry_analytics)
        root?.let {
            ViewCompat.setOnApplyWindowInsetsListener(it) { _, insets ->
                val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                it.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
                insets
            }
        }

        findViewById<ImageView>(R.id.btn_back_telemetry)?.setOnClickListener {
            finish()
        }

        tvDistance = findViewById(R.id.tv_7d_distance)
        tvDuration = findViewById(R.id.tv_7d_duration)
        tvRuns = findViewById(R.id.tv_7d_runs)
        tvCalories = findViewById(R.id.tv_7d_calories)

        tvChangeBadge = findViewById(R.id.tv_distance_change_badge)
        tvChangeSubtitle = findViewById(R.id.tv_change_subtitle)

        layoutBars = findViewById(R.id.layout_7day_bars)
        tvAvgPace = findViewById(R.id.tv_tech_avg_pace)
        tvAvgSpeed = findViewById(R.id.tv_tech_avg_speed)

        load7DayTelemetryData()
    }

    private fun load7DayTelemetryData() {
        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@TelemetryAnalyticsActivity).getActivities(page = 1, limit = 100)
                }
                val activities = if (response.isSuccessful && response.body() != null) {
                    response.body()!!
                } else {
                    emptyList()
                }

                val report = TelemetryStatsHelper.generate7DayReport(activities)
                bindReportToUi(report)
            } catch (_: Exception) {
                val emptyReport = TelemetryStatsHelper.generate7DayReport(emptyList())
                bindReportToUi(emptyReport)
            }
        }
    }

    private fun bindReportToUi(report: com.example.runtrack.util.Telemetry7DayReport) {
        tvDistance?.text = report.distanceFormatted
        tvDuration?.text = report.durationFormatted
        tvRuns?.text = report.runsFormatted
        tvCalories?.text = report.caloriesFormatted

        tvAvgPace?.text = report.avgPaceFormatted
        tvAvgSpeed?.text = report.avgSpeedFormatted

        tvChangeBadge?.text = report.distanceChangeFormatted
        if (report.distanceChangePercent >= 0) {
            tvChangeBadge?.setBackgroundResource(R.drawable.bg_badge_orange)
            tvChangeSubtitle?.text = String.format(
                Locale.US,
                "Tăng %.1f%% so với 7 ngày trước (%.1f km)",
                report.distanceChangePercent,
                report.prev7DayDistanceKm
            )
        } else {
            tvChangeBadge?.setBackgroundResource(R.drawable.bg_badge_dark)
            tvChangeSubtitle?.text = String.format(
                Locale.US,
                "Giảm %.1f%% so với 7 ngày trước (%.1f km)",
                Math.abs(report.distanceChangePercent),
                report.prev7DayDistanceKm
            )
        }

        renderBarChart(report.dailyDistances)
    }

    private fun renderBarChart(dailyList: List<DailyDistance>) {
        val container = layoutBars ?: return
        container.removeAllViews()

        val maxKm = dailyList.maxOfOrNull { it.distanceKm }?.coerceAtLeast(1.0) ?: 1.0
        val density = resources.displayMetrics.density

        for (item in dailyList) {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            }

            // Text on top of bar
            val tvKm = TextView(this).apply {
                text = if (item.distanceKm > 0) String.format(Locale.US, "%.1f", item.distanceKm) else ""
                textSize = 9f
                setTextColor(ContextCompat.getColor(this@TelemetryAnalyticsActivity, R.color.text_secondary))
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, (2 * density).toInt())
            }

            // Bar view
            val minBarHeightPx = (6 * density).toInt()
            val maxBarHeightPx = (80 * density).toInt()
            val heightPx = if (item.distanceKm > 0) {
                (minBarHeightPx + (item.distanceKm / maxKm) * (maxBarHeightPx - minBarHeightPx)).toInt()
            } else {
                minBarHeightPx
            }

            val barView = View(this).apply {
                layoutParams = LinearLayout.LayoutParams((18 * density).toInt(), heightPx)
                if (item.distanceKm > 0) {
                    setBackgroundResource(R.drawable.bg_status_badge_orange)
                } else {
                    setBackgroundResource(R.drawable.bg_day_inactive)
                }
            }

            // Day label below bar
            val tvLabel = TextView(this).apply {
                text = item.dayLabel
                textSize = 11f
                setTextColor(
                    if (item.distanceKm > 0)
                        ContextCompat.getColor(this@TelemetryAnalyticsActivity, R.color.kinetic_orange)
                    else
                        ContextCompat.getColor(this@TelemetryAnalyticsActivity, R.color.text_secondary)
                )
                gravity = Gravity.CENTER
                setPadding(0, (4 * density).toInt(), 0, 0)
            }

            col.addView(tvKm)
            col.addView(barView)
            col.addView(tvLabel)

            container.addView(col)
        }
    }
}
