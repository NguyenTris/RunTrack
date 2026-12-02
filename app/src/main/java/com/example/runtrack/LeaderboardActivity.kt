package com.example.runtrack

import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.model.progress.LeaderboardEntryDto
import com.example.runtrack.network.model.progress.LeaderboardResponse
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class LeaderboardActivity : AppCompatActivity() {

    private lateinit var rvRanks: RecyclerView
    private lateinit var toggleGroupScope: MaterialButtonToggleGroup
    private lateinit var btnTabGlobal: MaterialButton
    private lateinit var btnTabFriends: MaterialButton

    private lateinit var toggleGroupMetric: MaterialButtonToggleGroup
    private lateinit var btnMetric5k: MaterialButton
    private lateinit var btnMetricDistance: MaterialButton

    private var tvHeaderMetricValue: TextView? = null
    private var tvPrLabel: TextView? = null
    private var tvPrNumber: TextView? = null
    private var tvPrUnit: TextView? = null
    private var tvPrTitle: TextView? = null

    private lateinit var tvRunnersCountPodium: TextView
    private lateinit var tvNameRank1: TextView
    private lateinit var tvTimeRank1: TextView
    private lateinit var tvNameRank2: TextView
    private lateinit var tvTimeRank2: TextView
    private lateinit var tvNameRank3: TextView
    private lateinit var tvTimeRank3: TextView
    private lateinit var tvUserRankRatio: TextView
    private lateinit var tvUserNameSticky: TextView
    private var tvUserGap: TextView? = null
    private lateinit var tvUserTimeSticky: TextView

    private var currentScope: String = "global"
    private var currentMetric: String = "5k"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.fragment_leaderboard)

        val root = findViewById<android.view.View>(R.id.root_layout_leaderboard)
        root?.let {
            ViewCompat.setOnApplyWindowInsetsListener(it) { _, insets ->
                val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                it.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
                insets
            }
        }

        initViews()
        setupListeners()
        loadLeaderboard(currentScope, currentMetric)
    }

    private fun initViews() {
        rvRanks = findViewById(R.id.rv_leaderboard_ranks)
        rvRanks.layoutManager = LinearLayoutManager(this)

        toggleGroupScope = findViewById(R.id.toggle_group_leaderboard)
        btnTabGlobal = findViewById(R.id.btn_tab_global)
        btnTabFriends = findViewById(R.id.btn_tab_friends)

        toggleGroupMetric = findViewById(R.id.toggle_group_metric)
        btnMetric5k = findViewById(R.id.btn_metric_5k)
        btnMetricDistance = findViewById(R.id.btn_metric_distance)

        tvHeaderMetricValue = findViewById(R.id.tv_header_metric_value)
        tvPrLabel = findViewById(R.id.tv_pr_label)
        tvPrNumber = findViewById(R.id.tv_pr_number)
        tvPrUnit = findViewById(R.id.tv_pr_unit)
        tvPrTitle = findViewById(R.id.tv_pr_title)

        tvRunnersCountPodium = findViewById(R.id.tv_runners_count_podium)
        tvNameRank1 = findViewById(R.id.tv_name_rank1)
        tvTimeRank1 = findViewById(R.id.tv_time_rank1)
        tvNameRank2 = findViewById(R.id.tv_name_rank2)
        tvTimeRank2 = findViewById(R.id.tv_time_rank2)
        tvNameRank3 = findViewById(R.id.tv_name_rank3)
        tvTimeRank3 = findViewById(R.id.tv_time_rank3)

        tvUserRankRatio = findViewById(R.id.tv_user_rank_ratio)
        tvUserNameSticky = findViewById(R.id.tv_user_name_sticky)
        tvUserGap = findViewById(R.id.tv_user_gap)
        tvUserTimeSticky = findViewById(R.id.tv_user_time_sticky)
    }

    private fun setupListeners() {
        findViewById<TextView>(R.id.tv_btn_home)?.setOnClickListener { finish() }

        toggleGroupScope.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val isGlobal = checkedId == R.id.btn_tab_global
            setTabStyle(btnTabGlobal, isSelected = isGlobal)
            setTabStyle(btnTabFriends, isSelected = !isGlobal)
            currentScope = if (isGlobal) "global" else "friends"
            loadLeaderboard(currentScope, currentMetric)
        }

        toggleGroupMetric.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val is5k = checkedId == R.id.btn_metric_5k
            setTabStyle(btnMetric5k, isSelected = is5k)
            setTabStyle(btnMetricDistance, isSelected = !is5k)
            currentMetric = if (is5k) "5k" else "distance"
            loadLeaderboard(currentScope, currentMetric)
        }
    }

    private fun setTabStyle(button: MaterialButton, isSelected: Boolean) {
        val bgRes = if (isSelected) R.color.kinetic_orange else R.color.surface_card
        val textRes = if (isSelected) R.color.white else R.color.text_secondary
        button.setBackgroundColor(ContextCompat.getColor(this, bgRes))
        button.setTextColor(ContextCompat.getColor(this, textRes))
    }

    private fun loadLeaderboard(scope: String, metric: String) {
        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@LeaderboardActivity)
                        .getLeaderboard(scope = scope, metric = metric, limit = 20)
                }
                if (response.isSuccessful && response.body() != null) {
                    bindLeaderboard(response.body()!!)
                } else {
                    showErrorState("Không thể tải bảng xếp hạng")
                }
            } catch (_: Exception) {
                showErrorState("Lỗi kết nối máy chủ bảng xếp hạng")
            }
        }
    }

    private fun bindLeaderboard(data: LeaderboardResponse) {
        tvRunnersCountPodium.text = "${data.total_runners} người chạy"
        tvHeaderMetricValue?.text = if (data.metric == "5k") "PHÚT:GIÂY" else "QUÃNG ĐƯỜNG"

        bindPersonalRecordCard(data)
        bindCurrentUserCard(data)

        bindPodiumSlot(data.entries.getOrNull(0), tvNameRank1, tvTimeRank1)
        bindPodiumSlot(data.entries.getOrNull(1), tvNameRank2, tvTimeRank2)
        bindPodiumSlot(data.entries.getOrNull(2), tvNameRank3, tvTimeRank3)

        val remaining = data.entries.drop(3).map { entry ->
            val displayName = if (entry.is_current_user) "${entry.full_name} · Bạn" else entry.full_name
            LeaderboardRunner(
                rank = String.format(Locale.US, "%02d", entry.rank),
                name = displayName,
                location = "${entry.activities_count} buổi chạy",
                time = formatMetric(entry),
                avatarResId = R.drawable.ic_nav_profile,
                isHighlighted = entry.is_current_user
            )
        }

        rvRanks.adapter = LeaderboardAdapter(remaining) { runner ->
            Toast.makeText(this, "${runner.name} — ${runner.time}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun bindPersonalRecordCard(data: LeaderboardResponse) {
        val current = data.entries.firstOrNull { it.is_current_user }
        if (data.metric == "5k") {
            tvPrLabel?.text = "KỶ LỤC CÁ NHÂN"
            tvPrNumber?.text = "5 "
            tvPrUnit?.text = "KM "
            tvPrTitle?.text = "nhanh nhất"
        } else {
            tvPrLabel?.text = "KỶ LỤC CÁ NHÂN"
            val dist = current?.total_distance_km ?: 0.0
            tvPrNumber?.text = String.format(Locale.US, "%.1f ", dist)
            tvPrUnit?.text = "KM "
            tvPrTitle?.text = "tích lũy"
        }
    }

    private fun bindCurrentUserCard(data: LeaderboardResponse) {
        val current = data.entries.firstOrNull { it.is_current_user }
        val rankNumber = current?.rank ?: data.current_user_rank
        val rankText = rankNumber?.let { "#$it" } ?: "--"
        tvUserRankRatio.text = "$rankText / ${data.total_runners}"

        if (current == null) {
            tvUserNameSticky.text = "Chưa có xếp hạng"
            tvUserGap?.text = "Hoàn thành 1 buổi chạy để lên bảng xếp hạng"
            tvUserTimeSticky.text = "--"
            return
        }

        tvUserNameSticky.text = current.full_name.ifBlank { "Bạn" }
        tvUserTimeSticky.text = formatMetric(current)

        val above = data.entries.firstOrNull { it.rank == current.rank - 1 }
        if (data.metric == "5k") {
            if (above != null && above.best_5k_seconds != null && current.best_5k_seconds != null) {
                val diffSec = current.best_5k_seconds - above.best_5k_seconds
                val diffStr = if (diffSec > 0) "+${diffSec}s" else "đồng hạng"
                tvUserGap?.text = "Cách hạng ${above.rank}: $diffStr · 5K tốt nhất"
            } else {
                tvUserGap?.text = String.format(Locale.US, "%d buổi chạy · 5K tốt nhất", current.activities_count)
            }
        } else {
            if (above != null && above.total_distance_km > current.total_distance_km) {
                val gapKm = above.total_distance_km - current.total_distance_km
                tvUserGap?.text = String.format(Locale.US, "Cách hạng %d: %.2f km · %d buổi", above.rank, gapKm, current.activities_count)
            } else {
                tvUserGap?.text = String.format(Locale.US, "%d buổi chạy · %.1f KM", current.activities_count, current.total_distance_km)
            }
        }
    }

    private fun bindPodiumSlot(
        entry: LeaderboardEntryDto?,
        tvName: TextView,
        tvMetric: TextView
    ) {
        if (entry == null) {
            tvName.text = "--"
            tvMetric.text = "--"
            return
        }
        tvName.text = entry.full_name
        tvMetric.text = formatMetric(entry)
    }

    private fun formatMetric(entry: LeaderboardEntryDto): String {
        val disp = entry.metric_display
        if (!disp.isNullOrBlank()) {
            return disp
        }
        if (entry.avg_pace_display.isNotBlank()) {
            return entry.avg_pace_display
        }
        return String.format(Locale.US, "%.1f km", entry.total_distance_km)
    }

    private fun showErrorState(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        tvRunnersCountPodium.text = "0 người chạy"
        tvUserRankRatio.text = "-- / 0"
        tvUserNameSticky.text = "--"
        tvUserGap?.text = "Không thể tải dữ liệu"
        tvUserTimeSticky.text = "--"
        bindPodiumSlot(null, tvNameRank1, tvTimeRank1)
        bindPodiumSlot(null, tvNameRank2, tvTimeRank2)
        bindPodiumSlot(null, tvNameRank3, tvTimeRank3)
        rvRanks.adapter = LeaderboardAdapter(emptyList()) {}
    }
}
