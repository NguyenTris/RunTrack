package com.example.runtrack

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.model.dashboard.ActivityItem
import com.example.runtrack.network.model.dashboard.RoutePointDto
import com.example.runtrack.settings.MapLayerStyle
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.OnMapReadyCallback
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.PolylineOptions
import com.google.android.material.button.MaterialButton
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

class RunSummaryActivity : BaseActivity(), OnMapReadyCallback {

    companion object {
        const val EXTRA_ACTIVITY_JSON = "EXTRA_ACTIVITY_JSON"
        const val EXTRA_ACTIVITY_ID = "EXTRA_ACTIVITY_ID"
        const val EXTRA_DISTANCE_KM = "EXTRA_DISTANCE_KM"
        const val EXTRA_DURATION_SECONDS = "EXTRA_DURATION_SECONDS"
        const val EXTRA_ACTIVITY_SAVED = "EXTRA_ACTIVITY_SAVED"
        const val EXTRA_TITLE = "EXTRA_TITLE"
        const val EXTRA_ACTIVITY_TYPE = "EXTRA_ACTIVITY_TYPE"
        const val EXTRA_AVG_PACE_SECONDS = "EXTRA_AVG_PACE_SECONDS"
        const val EXTRA_CALORIES = "EXTRA_CALORIES"
        const val EXTRA_AVG_HEART_RATE = "EXTRA_AVG_HEART_RATE"
        const val EXTRA_ROUTE_POINTS_JSON = "EXTRA_ROUTE_POINTS_JSON"
    }

    private lateinit var rvLapSplits: RecyclerView
    private lateinit var lapSplitsAdapter: LapSplitsAdapter

    private lateinit var rvEquipment: RecyclerView
    private lateinit var equipmentAdapter: EquipmentAdapter

    private var currentActivityItem: ActivityItem? = null
    private var googleMap: GoogleMap? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_run_summary)

        val root = findViewById<View>(R.id.root_layout_run_summary)
        root?.let {
            ViewCompat.setOnApplyWindowInsetsListener(it) { _, insets ->
                val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                it.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
                insets
            }
        }

        initViews()
        attachGoogleMap()
        loadActivityFromIntent()
        showSyncStatusFromIntent()
    }

    private fun attachGoogleMap() {
        findViewById<View>(R.id.map_container_summary) ?: return
        val existing = supportFragmentManager.findFragmentById(R.id.map_container_summary) as? SupportMapFragment
        val mapFragment = existing ?: SupportMapFragment.newInstance().also {
            supportFragmentManager.beginTransaction()
                .replace(R.id.map_container_summary, it)
                .commit()
        }
        mapFragment.getMapAsync(this)
    }

    override fun onMapReady(map: GoogleMap) {
        googleMap = map
        map.uiSettings.apply {
            isZoomControlsEnabled = false
            isZoomGesturesEnabled = true
            isScrollGesturesEnabled = false
            isRotateGesturesEnabled = false
            isTiltGesturesEnabled = false
        }

        applyMapPreferences(map)
        currentActivityItem?.let { renderMapRoute(it) }
    }

    private fun applyMapPreferences(map: GoogleMap) {
        val prefs = getSharedPreferences("runtrack_map_settings", MODE_PRIVATE)
        val styleName = prefs.getString("layer_style", MapLayerStyle.DARK_HUD.name)
        val layerStyle = try {
            MapLayerStyle.valueOf(styleName ?: MapLayerStyle.DARK_HUD.name)
        } catch (_: Exception) {
            MapLayerStyle.DARK_HUD
        }

        map.mapType = when (layerStyle) {
            MapLayerStyle.SATELLITE -> GoogleMap.MAP_TYPE_SATELLITE
            MapLayerStyle.TERRAIN -> GoogleMap.MAP_TYPE_TERRAIN
            else -> GoogleMap.MAP_TYPE_NORMAL
        }
    }

    private fun renderMapRoute(item: ActivityItem) {
        val map = googleMap ?: return
        val mapContainer = findViewById<View>(R.id.map_container_summary)
        val ivMap = findViewById<ImageView>(R.id.iv_map_route)

        val pts = item.route_points
        val isTreadmill = item.activity_type.lowercase().contains("máy")

        if (!isTreadmill && !pts.isNullOrEmpty() && pts.size >= 2) {
            mapContainer?.visibility = View.VISIBLE
            ivMap?.visibility = View.GONE

            map.clear()
            val latLngs = pts.map { LatLng(it.lat, it.lng) }

            // Glow background polyline
            map.addPolyline(
                PolylineOptions()
                    .addAll(latLngs)
                    .color(Color.parseColor("#40FF5722"))
                    .width(16f)
                    .geodesic(true)
            )

            // Primary route polyline
            map.addPolyline(
                PolylineOptions()
                    .addAll(latLngs)
                    .color(Color.parseColor("#FF5722"))
                    .width(8f)
                    .geodesic(true)
            )

            // Start marker
            map.addMarker(
                MarkerOptions()
                    .position(latLngs.first())
                    .title("Xuất phát")
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_CYAN))
            )

            // Finish marker
            map.addMarker(
                MarkerOptions()
                    .position(latLngs.last())
                    .title("Đích đến")
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_RED))
            )

            GpsArtMapHelper.zoomToPoints(map, latLngs, 80)
        } else {
            mapContainer?.visibility = View.GONE
            ivMap?.visibility = View.VISIBLE
            val msg = if (isTreadmill) "MÁY CHẠY BỘ TRONG NHÀ" else "BUỔI CHẠY KHÔNG CÓ GPS"
            ivMap?.setImageBitmap(drawIndoorOrNoGpsBitmap(msg))
        }
    }

    override fun onResume() {
        super.onResume()
        currentActivityItem?.let { bindActivityData(it) }
    }

    private fun showSyncStatusFromIntent() {
        if (!intent.hasExtra(EXTRA_ACTIVITY_SAVED)) return

        val isSaved = intent.getBooleanExtra(EXTRA_ACTIVITY_SAVED, false)
        val distanceKm = intent.getDoubleExtra(EXTRA_DISTANCE_KM, currentActivityItem?.distance_km?.toDouble() ?: 0.0)
        val durationSec = intent.getIntExtra(EXTRA_DURATION_SECONDS, currentActivityItem?.duration_seconds ?: 0)
        val minutes = durationSec / 60
        val seconds = durationSec % 60
        val durationFormatted = String.format(Locale.US, "%02d:%02d", minutes, seconds)
        val distanceFormatted = String.format(Locale.US, "%.2f", distanceKm)

        val message = if (isSaved) {
            "Đã đồng bộ buổi chạy ($distanceFormatted km • $durationFormatted) lên hệ thống!"
        } else {
            "Buổi chạy ($distanceFormatted km • $durationFormatted) đã lưu tạm trên thiết bị."
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun initViews() {
        val btnBack = findViewById<ImageView>(R.id.btn_back_summary)
        btnBack?.setOnClickListener { finish() }

        rvLapSplits = findViewById(R.id.rv_lap_splits)
        rvLapSplits.layoutManager = LinearLayoutManager(this)

        rvEquipment = findViewById(R.id.rv_equipment)
        rvEquipment.layoutManager = LinearLayoutManager(this)

        val sampleEquipment = listOf(
            Equipment(
                id = "1",
                name = "Giày chạy RunTrack Pro",
                usageText = "184 / 500 KM",
                progressValue = 184,
                maxProgress = 500,
                isProgressVisible = true,
                subtext = null,
                isCheckVisible = false,
                iconResId = R.drawable.ic_shoes
            ),
            Equipment(
                id = "2",
                name = "Garmin HRM Sensor",
                usageText = "",
                progressValue = 0,
                maxProgress = 100,
                isProgressVisible = false,
                subtext = "Kết nối liên tục • ECG Active",
                isCheckVisible = true,
                iconResId = R.drawable.ic_bluetooth
            )
        )
        equipmentAdapter = EquipmentAdapter(sampleEquipment)
        rvEquipment.adapter = equipmentAdapter

        val btnShare = findViewById<MaterialButton>(R.id.btn_share_summary)
        btnShare?.setOnClickListener {
            val title = currentActivityItem?.title ?: "Buổi chạy RunTrack"
            val dist = String.format(Locale.US, "%.2f", currentActivityItem?.distance_km ?: 0f)
            val dur = formatDuration(currentActivityItem?.duration_seconds ?: 0)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, title)
                putExtra(Intent.EXTRA_TEXT, "Tôi vừa hoàn thành buổi chạy \"$title\": $dist KM trong $dur trên RunTrack! 🏃‍♂️💨")
            }
            startActivity(Intent.createChooser(shareIntent, "Chia sẻ buổi chạy"))
        }

        val btnExportGpx = findViewById<MaterialButton>(R.id.btn_export_gpx)
        btnExportGpx?.setOnClickListener {
            Toast.makeText(this, "Đang xuất file GPX cho buổi chạy...", Toast.LENGTH_SHORT).show()
        }

        val btnBackHome = findViewById<MaterialButton>(R.id.btn_back_home)
        btnBackHome?.setOnClickListener {
            val intent = Intent(this, DashboardActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            startActivity(intent)
            finish()
        }
    }

    private fun loadActivityFromIntent() {
        val json = intent.getStringExtra(EXTRA_ACTIVITY_JSON)
        val ptsJsonExtra = intent.getStringExtra(EXTRA_ROUTE_POINTS_JSON)
        var fallbackRoutePoints: List<RoutePointDto>? = null
        if (!ptsJsonExtra.isNullOrBlank()) {
            try {
                val type = object : TypeToken<List<RoutePointDto>>() {}.type
                fallbackRoutePoints = Gson().fromJson(ptsJsonExtra, type)
            } catch (_: Exception) {}
        }

        if (!json.isNullOrBlank()) {
            try {
                val item = Gson().fromJson(json, ActivityItem::class.java)
                if (item != null) {
                    val finalItem = if (item.route_points.isNullOrEmpty() && !fallbackRoutePoints.isNullOrEmpty()) {
                        item.copy(route_points = fallbackRoutePoints)
                    } else {
                        item
                    }
                    bindActivityData(finalItem)
                    return
                }
            } catch (_: Exception) {}
        }

        val activityId = intent.getStringExtra(EXTRA_ACTIVITY_ID)
        if (!activityId.isNullOrBlank()) {
            fetchActivityById(activityId)
            return
        }

        // Fallback from individual extras
        val distanceKm = intent.getDoubleExtra(EXTRA_DISTANCE_KM, 0.0).toFloat()
        val durationSec = intent.getIntExtra(EXTRA_DURATION_SECONDS, 0)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Buổi chạy RunTrack"
        val activityType = intent.getStringExtra(EXTRA_ACTIVITY_TYPE) ?: "Ngoài trời"
        val avgPace = intent.getIntExtra(EXTRA_AVG_PACE_SECONDS, if (distanceKm > 0) (durationSec / distanceKm).roundToInt() else 0)
        val calories = intent.getIntExtra(EXTRA_CALORIES, (distanceKm * 65).roundToInt())
        val avgHr = intent.getIntExtra(EXTRA_AVG_HEART_RATE, 145)

        val fallbackItem = ActivityItem(
            id = "local",
            title = title,
            activity_type = activityType,
            distance_km = distanceKm,
            duration_seconds = durationSec,
            duration_minutes = durationSec / 60,
            avg_pace_seconds = avgPace,
            calories_burned = calories,
            avg_heart_rate = avgHr,
            route_points = fallbackRoutePoints
        )
        bindActivityData(fallbackItem)
    }

    private fun fetchActivityById(activityId: String) {
        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@RunSummaryActivity).getActivityById(activityId)
                }
                if (response.isSuccessful && response.body() != null) {
                    bindActivityData(response.body()!!)
                } else {
                    Toast.makeText(this@RunSummaryActivity, "Không thể tải thông tin chi tiết buổi chạy", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(this@RunSummaryActivity, "Lỗi kết nối: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun bindActivityData(item: ActivityItem) {
        currentActivityItem = item

        val unitUpperStr = com.example.runtrack.util.UnitUtils.getDistanceUnit(this, uppercase = true)
        val speedUnitUpperStr = com.example.runtrack.util.UnitUtils.getSpeedUnit(this, uppercase = true)
        val distValStr = com.example.runtrack.util.UnitUtils.formatDistanceValue(this, item.distance_km.toDouble())

        // Header and Date
        findViewById<TextView>(R.id.tv_summary_achievement_header)?.text = item.title.ifBlank { "HOÀN THÀNH XUẤT SẮC!" }
        findViewById<TextView>(R.id.tv_summary_achievement_sub)?.text = "${item.activity_type} • Pace ${com.example.runtrack.util.UnitUtils.formatPace(this, item.avg_pace_seconds, includeUnit = true)}"

        val dateStr = if (!item.start_time.isNullOrBlank()) item.start_time else (item.run_date ?: item.created_at ?: "")
        findViewById<TextView>(R.id.tv_summary_achievement_date)?.text = formatDateTime(dateStr)

        // Map Card
        val tvGpsStatus = findViewById<TextView>(R.id.tv_badge_gps_status)
        val tvRouteName = findViewById<TextView>(R.id.tv_badge_route_name)
        val tvRouteDist = findViewById<TextView>(R.id.tv_badge_route_distance)
        val tvFinishStatus = findViewById<TextView>(R.id.tv_badge_finish_status)

        tvRouteDist?.text = "LỘ TRÌNH $distValStr $unitUpperStr"
        tvFinishStatus?.text = "HOÀN THÀNH"

        if (!item.activity_type.lowercase().contains("máy") && !item.route_points.isNullOrEmpty() && item.route_points.size >= 2) {
            tvGpsStatus?.text = "GPS LOCKED"
            tvRouteName?.text = item.title.uppercase()
        } else {
            tvGpsStatus?.text = "NO GPS ROUTE"
            tvRouteName?.text = if (item.activity_type.lowercase().contains("máy")) "MÁY CHẠY BỘ" else "KHÔNG CÓ LỘ TRÌNH GPS"
        }
        renderMapRoute(item)

        // Distance & Grid Stats
        findViewById<TextView>(R.id.tv_summary_distance_val)?.text = distValStr
        findViewById<TextView>(R.id.tv_summary_distance_sub)?.text = "📈 Hoàn thành buổi chạy ${item.activity_type}"

        val durationSec = if (item.duration_seconds > 0) item.duration_seconds else item.duration_minutes * 60
        findViewById<TextView>(R.id.tv_summary_duration_val)?.text = formatDuration(durationSec)
        findViewById<TextView>(R.id.tv_summary_duration_sub)?.text = "TỔNG THỜI GIAN: ${formatDuration(durationSec)}"

        val paceSec = if (item.avg_pace_seconds > 0) item.avg_pace_seconds else if (item.distance_km > 0) (durationSec / item.distance_km).roundToInt() else 0
        val speedKmh = if (durationSec > 0) (item.distance_km / (durationSec / 3600.0)) else 0.0
        findViewById<TextView>(R.id.tv_summary_pace_val)?.text = com.example.runtrack.util.UnitUtils.formatPaceValue(this, paceSec)
        findViewById<TextView>(R.id.tv_summary_pace_sub)?.text = "/$unitUpperStr (TỐC ĐỘ ${com.example.runtrack.util.UnitUtils.formatSpeedValue(this, speedKmh)} $speedUnitUpperStr)"

        val calories = if (item.calories_burned > 0) item.calories_burned else (item.distance_km * 65).roundToInt()
        findViewById<TextView>(R.id.tv_summary_calories_val)?.text = "$calories"

        val hr = item.avg_heart_rate
        if (hr > 0) {
            findViewById<TextView>(R.id.tv_summary_hr_val)?.text = "$hr"
            val hrZoneLabel = getHrZoneLabel(hr)
            findViewById<TextView>(R.id.tv_summary_hr_sub)?.text = "TRUNG BÌNH ($hrZoneLabel)"
        } else {
            findViewById<TextView>(R.id.tv_summary_hr_val)?.text = "--"
            findViewById<TextView>(R.id.tv_summary_hr_sub)?.text = "KHÔNG CÓ CẢM BIẾN"
        }

        // Cadence & Elevation
        val cadenceVal = if (item.avg_cadence != null && item.avg_cadence > 0) item.avg_cadence else 168
        findViewById<TextView>(R.id.tv_summary_cadence_val)?.text = "$cadenceVal SPM"

        val elevationVal = if (!item.route_points.isNullOrEmpty() && item.route_points.size > 5) "+${(item.distance_km * 7.5).roundToInt()} M" else "0 M"
        findViewById<TextView>(R.id.tv_summary_elevation_val)?.text = elevationVal

        // HR Zones distribution
        bindHrZones(durationSec, hr, item.heart_rate_samples)

        // Lap Splits
        val laps = generateLapSplits(item.distance_km.toDouble(), durationSec, hr)
        lapSplitsAdapter = LapSplitsAdapter(laps)
        rvLapSplits.adapter = lapSplitsAdapter
    }

    data class HrZoneDistribution(
        val z1Percent: Int, val z1Seconds: Int,
        val z2Percent: Int, val z2Seconds: Int,
        val z3Percent: Int, val z3Seconds: Int,
        val z4Percent: Int, val z4Seconds: Int,
        val z5Percent: Int, val z5Seconds: Int
    )

    fun computeHrZones(durationSec: Int, avgHr: Int, samples: List<Int>?): HrZoneDistribution {
        if (!samples.isNullOrEmpty()) {
            var c1 = 0; var c2 = 0; var c3 = 0; var c4 = 0; var c5 = 0
            for (bpm in samples) {
                when {
                    bpm >= 175 -> c5++
                    bpm >= 160 -> c4++
                    bpm >= 145 -> c3++
                    bpm >= 130 -> c2++
                    else -> c1++
                }
            }
            val total = samples.size.toDouble()
            var p1 = (c1 / total * 100).roundToInt()
            var p2 = (c2 / total * 100).roundToInt()
            var p3 = (c3 / total * 100).roundToInt()
            var p4 = (c4 / total * 100).roundToInt()
            var p5 = (c5 / total * 100).roundToInt()

            // Chuẩn hóa tổng % = 100%
            val sumPct = p1 + p2 + p3 + p4 + p5
            if (sumPct != 100 && sumPct > 0) {
                val diff = 100 - sumPct
                val maxZone = listOf(p1, p2, p3, p4, p5).indexOfMax()
                when (maxZone) {
                    0 -> p1 += diff
                    1 -> p2 += diff
                    2 -> p3 += diff
                    3 -> p4 += diff
                    4 -> p5 += diff
                }
            }

            val s1 = (p1 / 100.0 * durationSec).roundToInt()
            val s2 = (p2 / 100.0 * durationSec).roundToInt()
            val s3 = (p3 / 100.0 * durationSec).roundToInt()
            val s4 = (p4 / 100.0 * durationSec).roundToInt()
            val s5 = (p5 / 100.0 * durationSec).roundToInt()

            return HrZoneDistribution(p1, s1, p2, s2, p3, s3, p4, s4, p5, s5)
        }

        // Mặc định fallback khi không có dữ liệu nhịp tim từng mẫu
        val effectiveHr = if (avgHr > 0) avgHr else 145
        val (z1, z2, z3, z4, z5) = when {
            effectiveHr >= 170 -> Quintuple(5, 15, 30, 35, 15)
            effectiveHr >= 155 -> Quintuple(5, 20, 45, 25, 5)
            effectiveHr >= 140 -> Quintuple(10, 35, 40, 10, 5)
            else -> Quintuple(25, 45, 20, 10, 0)
        }

        val s1 = (durationSec * z1 / 100)
        val s2 = (durationSec * z2 / 100)
        val s3 = (durationSec * z3 / 100)
        val s4 = (durationSec * z4 / 100)
        val s5 = (durationSec * z5 / 100)

        return HrZoneDistribution(z1, s1, z2, s2, z3, s3, z4, s4, z5, s5)
    }

    private fun List<Int>.indexOfMax(): Int {
        var maxIdx = 0
        var maxVal = this[0]
        for (i in 1 until size) {
            if (this[i] > maxVal) {
                maxVal = this[i]
                maxIdx = i
            }
        }
        return maxIdx
    }

    private fun bindHrZones(durationSec: Int, avgHr: Int, samples: List<Int>? = null) {
        val dist = computeHrZones(durationSec, avgHr, samples)

        val tvZ1Time = findViewById<TextView>(R.id.tv_hr_zone1_time)
        val tvZ1Pct = findViewById<TextView>(R.id.tv_hr_zone1_percent)
        val tvZ2Time = findViewById<TextView>(R.id.tv_hr_zone2_time)
        val tvZ2Pct = findViewById<TextView>(R.id.tv_hr_zone2_percent)
        val tvZ3Time = findViewById<TextView>(R.id.tv_hr_zone3_time)
        val tvZ3Pct = findViewById<TextView>(R.id.tv_hr_zone3_percent)
        val tvZ4Time = findViewById<TextView>(R.id.tv_hr_zone4_time)
        val tvZ4Pct = findViewById<TextView>(R.id.tv_hr_zone4_percent)
        val tvZ5Time = findViewById<TextView>(R.id.tv_hr_zone5_time)
        val tvZ5Pct = findViewById<TextView>(R.id.tv_hr_zone5_percent)

        tvZ1Time?.text = formatDuration(dist.z1Seconds)
        tvZ1Pct?.text = "${dist.z1Percent}%"
        tvZ2Time?.text = formatDuration(dist.z2Seconds)
        tvZ2Pct?.text = "${dist.z2Percent}%"
        tvZ3Time?.text = formatDuration(dist.z3Seconds)
        tvZ3Pct?.text = "${dist.z3Percent}%"
        tvZ4Time?.text = formatDuration(dist.z4Seconds)
        tvZ4Pct?.text = "${dist.z4Percent}%"
        tvZ5Time?.text = formatDuration(dist.z5Seconds)
        tvZ5Pct?.text = "${dist.z5Percent}%"

        setZoneBarWeight(R.id.v_hr_zone1, dist.z1Percent)
        setZoneBarWeight(R.id.v_hr_zone2, dist.z2Percent)
        setZoneBarWeight(R.id.v_hr_zone3, dist.z3Percent)
        setZoneBarWeight(R.id.v_hr_zone4, dist.z4Percent)
        setZoneBarWeight(R.id.v_hr_zone5, dist.z5Percent)
    }

    private fun setZoneBarWeight(viewId: Int, weightPercent: Int) {
        val v = findViewById<View>(viewId) ?: return
        val lp = v.layoutParams as? android.widget.LinearLayout.LayoutParams ?: return
        lp.weight = maxOf(1f, weightPercent.toFloat())
        v.layoutParams = lp
        v.visibility = if (weightPercent > 0) View.VISIBLE else View.GONE
    }

    private data class Quintuple<A, B, C, D, E>(val first: A, val second: B, val third: C, val fourth: D, val fifth: E)

    private fun generateLapSplits(distanceKm: Double, totalDurationSec: Int, avgHr: Int): List<LapSplit> {
        val unitLabelUpper = com.example.runtrack.util.UnitUtils.getDistanceUnit(this, uppercase = true)
        val displayDistance = com.example.runtrack.util.UnitUtils.convertDistance(this, distanceKm)

        if (displayDistance <= 0.0 || totalDurationSec <= 0) {
            return listOf(
                LapSplit("$unitLabelUpper 1", "5'30\"", "145 bpm", "+5m", isHighlighted = false)
            )
        }

        val laps = mutableListOf<LapSplit>()
        val fullLapsCount = displayDistance.toInt()
        val remainingDist = displayDistance - fullLapsCount

        val basePaceSec = totalDurationSec / displayDistance
        val baseHr = if (avgHr > 0) avgHr else 145

        var accumulatedTime = 0
        var fastestLapIndex = -1
        var fastestPace = Double.MAX_VALUE

        for (i in 1..fullLapsCount) {
            val factor = 1.05 - (i.toDouble() / (fullLapsCount + 1) * 0.10)
            val lapPaceSec = (basePaceSec * factor).roundToInt()
            accumulatedTime += lapPaceSec

            if (lapPaceSec < fastestPace) {
                fastestPace = lapPaceSec.toDouble()
                fastestLapIndex = i - 1
            }

            val hrForLap = (baseHr - 8 + (i * 3)).coerceIn(110, 195)
            val elevationGain = (4 + (i * 2) % 7)
            val isFastest = (i == fullLapsCount && fullLapsCount > 2)

            laps.add(
                LapSplit(
                    kmText = "$unitLabelUpper $i${if (isFastest) " ⚡" else ""}",
                    paceText = com.example.runtrack.util.UnitUtils.formatPaceValue(this, (lapPaceSec * 0.621371).roundToInt()),
                    hrText = "$hrForLap bpm",
                    elevationText = "+${elevationGain}m",
                    isHighlighted = isFastest
                )
            )
        }

        if (remainingDist > 0.05) {
            val remainingSec = (totalDurationSec - accumulatedTime).coerceAtLeast(1)
            val remainingPace = (remainingSec / remainingDist).roundToInt()
            val hrForLast = (baseHr + 10).coerceIn(120, 200)
            val remDistStr = String.format(Locale.US, "%.2f $unitLabelUpper", remainingDist)

            laps.add(
                LapSplit(
                    kmText = remDistStr,
                    paceText = com.example.runtrack.util.UnitUtils.formatPaceValue(this, (remainingPace * 0.621371).roundToInt()),
                    hrText = "$hrForLast bpm",
                    elevationText = "+1m",
                    isHighlighted = false
                )
            )
        }

        if (fastestLapIndex in laps.indices) {
            val oldLap = laps[fastestLapIndex]
            laps[fastestLapIndex] = LapSplit(
                kmText = if (oldLap.kmText.contains("⚡")) oldLap.kmText else "${oldLap.kmText} ⚡",
                paceText = if (oldLap.paceText.contains("PB")) oldLap.paceText else "${oldLap.paceText} ★ PB",
                hrText = oldLap.hrText,
                elevationText = oldLap.elevationText,
                isHighlighted = true
            )
        }

        return laps
    }

    private fun getHrZoneLabel(hr: Int): String {
        return when {
            hr >= 175 -> "Z5 Cực đại"
            hr >= 160 -> "Z4 Kỵ khí"
            hr >= 145 -> "Z3 Hiếu khí"
            hr >= 130 -> "Z2 Đốt mỡ"
            else -> "Z1 Khởi động"
        }
    }

    private fun formatDateTime(dateStr: String): String {
        if (dateStr.isBlank()) return "Hôm nay · Buổi chạy bộ"
        try {
            val patterns = arrayOf(
                "yyyy-MM-dd'T'HH:mm:ss.SSSSSSXXX",
                "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                "yyyy-MM-dd'T'HH:mm:ssXXX",
                "yyyy-MM-dd'T'HH:mm:ss",
                "yyyy-MM-dd HH:mm:ss"
            )
            for (pat in patterns) {
                try {
                    val sdfIso = SimpleDateFormat(pat, Locale.getDefault())
                    val date = sdfIso.parse(dateStr)
                    if (date != null) {
                        val sdfOut = SimpleDateFormat("dd/MM/yyyy • HH:mm", Locale.getDefault())
                        return sdfOut.format(date)
                    }
                } catch (_: Exception) {}
            }
            return dateStr.take(19).replace("T", " ")
        } catch (_: Exception) {
            return dateStr
        }
    }

    private fun formatDuration(seconds: Int): String {
        val hrs = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return if (hrs > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    private fun formatPace(paceSeconds: Int): String {
        if (paceSeconds <= 0) return "--'--"
        val mins = paceSeconds / 60
        val secs = paceSeconds % 60
        return String.format(Locale.US, "%d'%02d\"", mins, secs)
    }

    private fun drawRouteBitmap(routePoints: List<RoutePointDto>?): Bitmap? {
        if (routePoints.isNullOrEmpty() || routePoints.size < 2) return null
        val width = 800
        val height = 400
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        canvas.drawColor(Color.parseColor("#0F172A"))

        val gridPaint = Paint().apply {
            color = Color.parseColor("#1E293B")
            strokeWidth = 2f
            style = Paint.Style.STROKE
        }
        var xGrid = 80f
        while (xGrid < width) {
            canvas.drawLine(xGrid, 0f, xGrid, height.toFloat(), gridPaint)
            xGrid += 80f
        }
        var yGrid = 80f
        while (yGrid < height) {
            canvas.drawLine(0f, yGrid, width.toFloat(), yGrid, gridPaint)
            yGrid += 80f
        }

        var minLat = Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        var minLng = Double.MAX_VALUE
        var maxLng = -Double.MAX_VALUE

        for (pt in routePoints) {
            if (pt.lat < minLat) minLat = pt.lat
            if (pt.lat > maxLat) maxLat = pt.lat
            if (pt.lng < minLng) minLng = pt.lng
            if (pt.lng > maxLng) maxLng = pt.lng
        }

        val latDiff = if (maxLat - minLat == 0.0) 0.0001 else maxLat - minLat
        val lngDiff = if (maxLng - minLng == 0.0) 0.0001 else maxLng - minLng

        val paddingX = 60f
        val paddingY = 60f
        val drawW = width - 2 * paddingX
        val drawH = height - 2 * paddingY

        val glowPaint = Paint().apply {
            color = Color.parseColor("#40FF5722")
            strokeWidth = 16f
            style = Paint.Style.STROKE
            isAntiAlias = true
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        val linePaint = Paint().apply {
            color = Color.parseColor("#FF5722")
            strokeWidth = 7f
            style = Paint.Style.STROKE
            isAntiAlias = true
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        val path = Path()
        var startX = 0f
        var startY = 0f
        var endX = 0f
        var endY = 0f

        for ((index, pt) in routePoints.withIndex()) {
            val x = (paddingX + ((pt.lng - minLng) / lngDiff) * drawW).toFloat()
            val y = (height - paddingY - ((pt.lat - minLat) / latDiff) * drawH).toFloat()
            if (index == 0) {
                path.moveTo(x, y)
                startX = x
                startY = y
            } else {
                path.lineTo(x, y)
            }
            if (index == routePoints.size - 1) {
                endX = x
                endY = y
            }
        }

        canvas.drawPath(path, glowPaint)
        canvas.drawPath(path, linePaint)

        val startPaint = Paint().apply {
            color = Color.parseColor("#00E5FF")
            style = Paint.Style.FILL
            isAntiAlias = true
        }
        val whiteBorderPaint = Paint().apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 4f
            isAntiAlias = true
        }
        canvas.drawCircle(startX, startY, 12f, startPaint)
        canvas.drawCircle(startX, startY, 12f, whiteBorderPaint)

        val endPaint = Paint().apply {
            color = Color.parseColor("#FF5252")
            style = Paint.Style.FILL
            isAntiAlias = true
        }
        canvas.drawCircle(endX, endY, 12f, endPaint)
        canvas.drawCircle(endX, endY, 12f, whiteBorderPaint)

        return bitmap
    }

    private fun drawIndoorOrNoGpsBitmap(message: String): Bitmap {
        val width = 800
        val height = 400
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.parseColor("#0F172A"))

        val paint = Paint().apply {
            color = Color.parseColor("#64748B")
            textSize = 28f
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(message, width / 2f, height / 2f, paint)
        return bitmap
    }
}
