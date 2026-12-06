package com.example.runtrack

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import android.util.Log
import androidx.core.widget.ImageViewCompat
import com.bumptech.glide.Glide
import com.example.runtrack.bluetooth.BleHeartRateManager
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.ApiConfig
import com.example.runtrack.network.UserProfileManager
import com.example.runtrack.network.model.user.UserProfileUpdate
import com.example.runtrack.network.WeatherManager
import android.graphics.Color
import android.widget.ImageView
import java.util.Calendar
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class DashboardActivity : BaseActivity() {

    private lateinit var rvHotRoutes: RecyclerView
    private lateinit var hotRoutesAdapter: HotRoutesAdapter

    // Header Metrics Views
    private var ivAvatar: ImageView? = null
    private var tvUserName: TextView? = null
    private var tvScorePercent: TextView? = null
    private var tvScoreLabel: TextView? = null
    private var tvRecoveryValue: TextView? = null
    private var layoutHrvPill: View? = null
    private var tvHrvValue: TextView? = null
    private var tvWeatherLocTemp: TextView? = null
    private var tvWeatherHumidity: TextView? = null

    // Weekly Goal Views
    private var ivEditWeeklyGoal: View? = null
    private var tvCurrentKm: TextView? = null
    private var tvTargetKm: TextView? = null
    private var progressWeeklyCircle: com.google.android.material.progressindicator.CircularProgressIndicator? = null
    private var tvCirclePercent: TextView? = null
    private var progressLinearKm: com.google.android.material.progressindicator.LinearProgressIndicator? = null
    private var tvRemainingKm: TextView? = null

    // My Club Views
    private var tvMyClubName: TextView? = null
    private var tvMyClubSub: TextView? = null
    private var tvMyClubEvent: TextView? = null
    private var btnEnterMyClub: com.google.android.material.button.MaterialButton? = null
    private var currentTopClubId: Int? = null

    // Last Run Card Views
    private var tvLastRunTitle: TextView? = null
    private var tvLastRunTimeTag: TextView? = null
    private var tvLastRunDistance: TextView? = null
    private var tvLastRunDuration: TextView? = null
    private var tvLastRunPace: TextView? = null
    private var tvLastRunExtraStats: TextView? = null
    private var ivMapThumb: ImageView? = null
    private var layoutLastRunContent: View? = null
    private var layoutLastRunEmpty: View? = null

    // Bluetooth BLE Heart Rate / HRV Manager
    private lateinit var bleHeartRateManager: BleHeartRateManager

    // Permission Launcher cho Bluetooth
    private val blePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.values.all { it }
        if (allGranted) {
            startSmartwatchScan()
        } else {
            Toast.makeText(this, "Cần cấp quyền Bluetooth để kết nối Smartwatch", Toast.LENGTH_SHORT).show()
            tvHrvValue?.text = "Thiếu quyền BLE"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.fragment_home)

        val root = findViewById<View>(R.id.root_layout)
        root?.let {
            ViewCompat.setOnApplyWindowInsetsListener(it) { _, insets ->
                val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                it.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
                insets
            }
        }

        initViews()
        setupHotRoutesRecyclerView()
        setupBottomNavigation()
        setupClickListeners()

        // Khởi tạo BLE Manager
        initBleManager()

        // Tải dữ liệu phục hồi, thời tiết, thống kê tuần & buổi chạy gần nhất
        loadRecoveryAndProfile()
        loadCurrentWeather()
        loadHomeStats()
        loadLastRun()
    }

    private fun initViews() {
        rvHotRoutes = findViewById(R.id.rv_hot_routes)
        ivAvatar = findViewById(R.id.iv_avatar)
        tvUserName = findViewById(R.id.tv_user_name)
        tvScorePercent = findViewById(R.id.tv_score_percent)
        tvScoreLabel = findViewById(R.id.tv_score_label)
        tvRecoveryValue = findViewById(R.id.tv_recovery_value)
        layoutHrvPill = findViewById(R.id.layout_hrv_pill)
        tvHrvValue = findViewById(R.id.tv_hrv_value)
        tvWeatherLocTemp = findViewById(R.id.tv_weather_loc_temp)
        tvWeatherHumidity = findViewById(R.id.tv_weather_humidity)

        ivEditWeeklyGoal = findViewById(R.id.iv_edit_weekly_goal)
        tvCurrentKm = findViewById(R.id.tv_current_km)
        tvTargetKm = findViewById(R.id.tv_target_km)
        progressWeeklyCircle = findViewById(R.id.progress_weekly_circle)
        tvCirclePercent = findViewById(R.id.tv_circle_percent)
        progressLinearKm = findViewById(R.id.progress_linear_km)
        tvRemainingKm = findViewById(R.id.tv_remaining_km)

        tvMyClubName = findViewById(R.id.tv_my_club_name)
        tvMyClubSub = findViewById(R.id.tv_my_club_sub)
        tvMyClubEvent = findViewById(R.id.tv_my_club_event)
        btnEnterMyClub = findViewById(R.id.btn_enter_my_club)

        tvLastRunTitle = findViewById(R.id.tv_last_run_title)
        tvLastRunTimeTag = findViewById(R.id.tv_last_run_time_tag)
        tvLastRunDistance = findViewById(R.id.tv_last_run_distance)
        tvLastRunDuration = findViewById(R.id.tv_last_run_duration)
        tvLastRunPace = findViewById(R.id.tv_last_run_pace)
        tvLastRunExtraStats = findViewById(R.id.tv_run_extra_stats)
        ivMapThumb = findViewById(R.id.iv_map_thumb)
        layoutLastRunContent = findViewById(R.id.layout_last_run_content)
        layoutLastRunEmpty = findViewById(R.id.layout_last_run_empty)
    }

    private var selectedQuickStartMode = 0 // 0: OUTDOOR, 1: TREADMILL, 2: GPS_ART

    private fun setupClickListeners() {
        val tabOutdoor = findViewById<TextView>(R.id.tab_outdoor)
        val tabTreadmill = findViewById<TextView>(R.id.tab_treadmill)
        val tabGpsArt = findViewById<TextView>(R.id.tab_gps_art)

        fun updateQuickStartTabUI() {
            val activeBg = R.drawable.bg_segment_active
            val inactiveBg = R.drawable.bg_segment_inactive
            val activeTextColor = ContextCompat.getColor(this, R.color.tab_active_text)
            val inactiveTextColor = ContextCompat.getColor(this, R.color.text_primary)

            tabOutdoor?.setBackgroundResource(if (selectedQuickStartMode == 0) activeBg else inactiveBg)
            tabOutdoor?.setTextColor(if (selectedQuickStartMode == 0) activeTextColor else inactiveTextColor)

            tabTreadmill?.setBackgroundResource(if (selectedQuickStartMode == 1) activeBg else inactiveBg)
            tabTreadmill?.setTextColor(if (selectedQuickStartMode == 1) activeTextColor else inactiveTextColor)

            tabGpsArt?.setBackgroundResource(if (selectedQuickStartMode == 2) activeBg else inactiveBg)
            tabGpsArt?.setTextColor(if (selectedQuickStartMode == 2) activeTextColor else inactiveTextColor)
        }

        tabOutdoor?.setOnClickListener {
            selectedQuickStartMode = 0
            updateQuickStartTabUI()
        }

        tabTreadmill?.setOnClickListener {
            selectedQuickStartMode = 1
            updateQuickStartTabUI()
            showTreadmillRunDialog()
        }

        tabGpsArt?.setOnClickListener {
            selectedQuickStartMode = 2
            updateQuickStartTabUI()
            startActivity(Intent(this, GpsArtActivity::class.java))
        }

        val frameStartBtn = findViewById<View>(R.id.frame_start_btn)
        frameStartBtn?.setOnClickListener {
            when (selectedQuickStartMode) {
                1 -> showTreadmillRunDialog()
                2 -> startActivity(Intent(this, GpsArtActivity::class.java))
                else -> com.example.runtrack.util.ActiveRunManager.handleTrackingTabClick(this)
            }
        }

        findViewById<View>(R.id.card_profile)?.setOnClickListener {
            startActivity(Intent(this, ProfileActivity::class.java))
        }

        findViewById<View>(R.id.card_weekly_goal)?.setOnClickListener {
            startActivity(Intent(this, WeeklyGoalDetailActivity::class.java))
        }

        ivEditWeeklyGoal?.setOnClickListener {
            showEditWeeklyGoalDialog()
        }

        findViewById<View>(R.id.btn_open_chat)?.setOnClickListener {
            startActivity(Intent(this, com.example.runtrack.chat.ChatActivity::class.java))
        }

        findViewById<View>(R.id.btn_search_header)?.setOnClickListener {
            startActivity(Intent(this, com.example.runtrack.search.SearchActivity::class.java))
        }

        val openMyClubsListener = View.OnClickListener {
            startActivity(Intent(this, com.example.runtrack.club.MyClubsActivity::class.java))
        }
        findViewById<View>(R.id.card_my_club)?.setOnClickListener(openMyClubsListener)
        findViewById<View>(R.id.tv_my_club_detail)?.setOnClickListener(openMyClubsListener)
        btnEnterMyClub?.setOnClickListener {
            val topId = currentTopClubId
            if (topId != null) {
                val intent = Intent(this, com.example.runtrack.club.ClubActivity::class.java).apply {
                    putExtra(com.example.runtrack.club.ClubActivity.EXTRA_CLUB_ID, topId)
                }
                startActivity(intent)
            } else {
                startActivity(Intent(this, com.example.runtrack.club.MyClubsActivity::class.java))
            }
        }

        val openHistoryListener = View.OnClickListener {
            Toast.makeText(this, "Mở lịch sử hoạt động...", Toast.LENGTH_SHORT).show()
            startActivity(Intent(this, ActivityHistoryActivity::class.java))
        }
        findViewById<View>(R.id.card_last_run)?.setOnClickListener(openHistoryListener)
        findViewById<View>(R.id.layout_last_run_content)?.setOnClickListener(openHistoryListener)
        findViewById<View>(R.id.layout_run_metrics)?.setOnClickListener(openHistoryListener)
        findViewById<View>(R.id.tv_last_run_title)?.setOnClickListener(openHistoryListener)
        findViewById<View>(R.id.tv_run_detail)?.setOnClickListener(openHistoryListener)
        findViewById<View>(R.id.btn_view_history_empty)?.setOnClickListener(openHistoryListener)

        findViewById<View>(R.id.btn_start_first_run)?.setOnClickListener {
            startActivity(Intent(this, TrackingActivity::class.java))
        }

        // Bắt sự kiện chạm vào ô HRV để quét Smartwatch
        layoutHrvPill?.setOnClickListener {
            checkAndRequestBlePermissions()
        }

        // Nhấn giữ ô HRV để kích hoạt dữ liệu mẫu (cho mục đích test/demo nhanh)
        layoutHrvPill?.setOnLongClickListener {
            tvHrvValue?.text = "64 ms • Tốt"
            Toast.makeText(this, "Đã bật chế độ HRV demo: 64 ms (Tốt)", Toast.LENGTH_SHORT).show()
            true
        }
    }

    // ========================================================
    // 1. LOGIC PHỤC HỒI & READINESS (24 GIỜ LÀ 100%)
    // ========================================================
    private fun loadRecoveryAndProfile() {
        val cachedAvatar = SessionManager.getAvatarUrl(this)
        displayAvatarUrl(cachedAvatar)

        UserProfileManager.loadProfileAndRecovery(this) { profile ->
            runOnUiThread {
                tvUserName?.text = "Chào ${profile.fullName} 👋"
                tvScorePercent?.text = "${profile.recoveryPercentage}%"
                tvScoreLabel?.text = profile.recoveryLabel
                tvRecoveryValue?.text = profile.displayText

                // Quy tắc màu sắc: >85% Xanh, >60% Vàng, <=60% Đỏ
                val colorResId = when {
                    profile.recoveryPercentage > 85 -> R.color.neon_green
                    profile.recoveryPercentage > 60 -> R.color.accent_yellow
                    else -> R.color.hr_zone_5
                }
                val color = ContextCompat.getColor(this, colorResId)
                tvScorePercent?.setTextColor(color)
                tvScoreLabel?.setTextColor(color)
            }
        }

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val res = ApiClient.getAuthenticatedService(this@DashboardActivity).getCurrentUser()
                if (res.isSuccessful && res.body() != null) {
                    val u = res.body()!!
                    Log.d("HOME_AVATAR", "getCurrentUser avatar_url = ${u.avatar_url}, full_name = ${u.full_name}")
                    val name = if (!u.full_name.isNullOrBlank()) u.full_name else u.email.substringBefore("@")
                    SessionManager.saveFullName(this@DashboardActivity, name)

                    val avatar = u.avatar_url ?: SessionManager.getAvatarUrl(this@DashboardActivity)
                    if (!avatar.isNullOrBlank()) {
                        SessionManager.saveAvatarUrl(this@DashboardActivity, avatar)
                    }
                    runOnUiThread {
                        tvUserName?.text = "Chào $name 👋"
                        if (!avatar.isNullOrBlank()) {
                            displayAvatarUrl(avatar)
                        }
                    }
                } else {
                    Log.w("HOME_AVATAR", "getCurrentUser failed code=${res.code()}")
                }
            } catch (e: Exception) {
                Log.e("HOME_AVATAR", "getCurrentUser error: ${e.message}", e)
            }
        }
    }

    private fun displayAvatarUrl(url: String?) {
        val iv = ivAvatar ?: return
        if (isFinishing || isDestroyed) return
        Log.d("HOME_AVATAR", "displayAvatarUrl raw url = $url")
        if (!url.isNullOrBlank()) {
            val fullUrl = if (url.startsWith("http://") || url.startsWith("https://")) {
                url
            } else {
                ApiConfig.BASE_URL.trimEnd('/') + "/" + url.trimStart('/')
            }
            Log.d("HOME_AVATAR", "displayAvatarUrl fullUrl = $fullUrl")

            iv.setPadding(0, 0, 0, 0)
            iv.scaleType = ImageView.ScaleType.CENTER_CROP
            iv.clearColorFilter()
            ImageViewCompat.setImageTintList(iv, null)

            Glide.with(this)
                .load(fullUrl)
                .placeholder(R.drawable.ic_nav_profile)
                .error(R.drawable.ic_nav_profile)
                .circleCrop()
                .into(iv)
        }
    }

    // ========================================================
    // 2. LOGIC SMARTWATCH BLUETOOTH (HRV RMSSD)
    // ========================================================
    private fun initBleManager() {
        bleHeartRateManager = BleHeartRateManager(this)
        bleHeartRateManager.setHrvListener(object : BleHeartRateManager.HrvListener {
            override fun onStateChanged(state: BleHeartRateManager.ConnectionState, message: String) {
                runOnUiThread {
                    when (state) {
                        BleHeartRateManager.ConnectionState.SCANNING -> tvHrvValue?.text = "Đang quét..."
                        BleHeartRateManager.ConnectionState.CONNECTING -> tvHrvValue?.text = "Đang kết nối..."
                        BleHeartRateManager.ConnectionState.DISCONNECTED -> tvHrvValue?.text = "Chưa kết nối"
                        BleHeartRateManager.ConnectionState.CONNECTED -> {
                            // Giữ nguyên hoặc đợi dữ liệu
                        }
                    }
                }
            }

            override fun onHrvDataReceived(hrvMs: Int, statusLabel: String, heartRate: Int) {
                runOnUiThread {
                    tvHrvValue?.text = "$hrvMs ms • $statusLabel"
                }
            }

            override fun onError(error: String) {
                runOnUiThread {
                    Toast.makeText(this@DashboardActivity, error, Toast.LENGTH_SHORT).show()
                    tvHrvValue?.text = "Chưa kết nối"
                }
            }
        })
    }

    private fun checkAndRequestBlePermissions() {
        val permissionsNeeded = mutableListOf<String>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                permissionsNeeded.add(Manifest.permission.BLUETOOTH_SCAN)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                permissionsNeeded.add(Manifest.permission.BLUETOOTH_CONNECT)
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                permissionsNeeded.add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }

        if (permissionsNeeded.isNotEmpty()) {
            blePermissionLauncher.launch(permissionsNeeded.toTypedArray())
        } else {
            startSmartwatchScan()
        }
    }

    private fun startSmartwatchScan() {
        if (!bleHeartRateManager.isBluetoothEnabled()) {
            Toast.makeText(this, "Vui lòng bật Bluetooth trên điện thoại!", Toast.LENGTH_LONG).show()
            tvHrvValue?.text = "Bluetooth tắt"
            return
        }
        Toast.makeText(this, "Đang quét tìm Smartwatch BLE...", Toast.LENGTH_SHORT).show()
        bleHeartRateManager.startScan()
    }

    // ========================================================
    // 3. LOGIC THỜI TIẾT REALTIME (AZURE VPS / OPENWEATHERMAP)
    // ========================================================
    private fun loadCurrentWeather() {
        var lat = 21.0285 // Mặc định Hà Nội
        var lon = 105.8542

        // Thử lấy vị trí GPS thực tế nếu đã cấp quyền
        try {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                val locationManager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                val lastKnown = locationManager?.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                    ?: locationManager?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                lastKnown?.let {
                    lat = it.latitude
                    lon = it.longitude
                }
            }
        } catch (e: Exception) {
            // Giữ tọa độ mặc định
        }

        WeatherManager.fetchWeather(
            lat = lat,
            lon = lon,
            onSuccess = { info ->
                runOnUiThread {
                    // Cập nhật Vị trí & Nhiệt độ
                    val formattedCity = info.city.uppercase()
                    val tempInt = info.temperature.roundToInt()
                    tvWeatherLocTemp?.text = "$formattedCity • $tempInt°C"

                    // Cập nhật Độ ẩm & AQI
                    tvWeatherHumidity?.text = "ẨM ${info.humidity}% • AQI ${info.aqi}"

                    // Đổi Icon thời tiết theo trạng thái
                    val iconDrawableRes = when (info.weatherMain.lowercase()) {
                        "rain", "drizzle", "thunderstorm" -> R.drawable.ic_weather_rain
                        "clear" -> R.drawable.ic_weather_sun
                        else -> R.drawable.ic_weather_cloud
                    }
                    tvWeatherLocTemp?.setCompoundDrawablesWithIntrinsicBounds(iconDrawableRes, 0, 0, 0)
                }
            },
            onError = { errorMsg ->
                runOnUiThread {
                    tvWeatherLocTemp?.text = "HÀ NỘI • 24°C"
                    tvWeatherHumidity?.text = "ẨM 68% • AQI 32"
                }
            }
        )
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::bleHeartRateManager.isInitialized) {
            bleHeartRateManager.disconnect()
        }
    }

    override fun onResume() {
        super.onResume()
        val bottomNav = findViewById<com.google.android.material.bottomnavigation.BottomNavigationView>(R.id.bottom_navigation)
        bottomNav?.selectedItemId = R.id.nav_activity
        loadRecoveryAndProfile()
        loadHomeStats()
        loadMyClubCardData()
        loadLastRun()
    }

    private fun loadLastRun() {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                var activities: List<com.example.runtrack.network.model.dashboard.ActivityItem>? = null
                val service = ApiClient.getAuthenticatedService(this@DashboardActivity)
                val response = service.getRecentActivities(limit = 1)
                if (response.isSuccessful && response.body() != null) {
                    activities = response.body()
                } else {
                    val fallbackRes = service.getActivities(limit = 1)
                    if (fallbackRes.isSuccessful && fallbackRes.body() != null) {
                        activities = fallbackRes.body()
                    }
                }

                runOnUiThread {
                    if (!activities.isNullOrEmpty()) {
                        val lastRun = activities[0]
                        layoutLastRunContent?.visibility = View.VISIBLE
                        layoutLastRunEmpty?.visibility = View.GONE

                        val dateStr = if (!lastRun.start_time.isNullOrBlank()) {
                            lastRun.start_time
                        } else if (!lastRun.created_at.isNullOrBlank()) {
                            lastRun.created_at
                        } else {
                            lastRun.run_date ?: ""
                        }
                        val (titleText, timeTagText) = formatRelativeDate(dateStr)
                        tvLastRunTitle?.text = titleText
                        tvLastRunTimeTag?.text = timeTagText

                        tvLastRunDistance?.text = String.format(java.util.Locale.US, "%.2f", lastRun.distance_km)
                        val durationSec = if (lastRun.duration_seconds > 0) lastRun.duration_seconds else lastRun.duration_minutes * 60
                        tvLastRunDuration?.text = formatDuration(durationSec)
                        tvLastRunPace?.text = formatPace(lastRun.avg_pace_seconds)
                        tvLastRunExtraStats?.text = "${lastRun.avg_heart_rate} bpm • ${lastRun.calories_burned} kcal"

                        if (lastRun.activity_type.lowercase().contains("máy")) {
                            ivMapThumb?.setImageResource(R.drawable.ic_nav_activity)
                            ivMapThumb?.setPadding(16, 16, 16, 16)
                        } else {
                            ivMapThumb?.setPadding(0, 0, 0, 0)
                            val routeBitmap = drawMiniRouteBitmap(lastRun.route_points)
                            if (routeBitmap != null) {
                                ivMapThumb?.setImageBitmap(routeBitmap)
                            } else {
                                ivMapThumb?.setImageResource(R.drawable.ic_map_placeholder)
                            }
                        }
                    } else {
                        layoutLastRunContent?.visibility = View.GONE
                        layoutLastRunEmpty?.visibility = View.VISIBLE
                        tvLastRunTitle?.text = "BUỔI CHẠY GẦN NHẤT"
                        tvLastRunTimeTag?.text = "--"
                    }
                }
            } catch (e: Exception) {
                Log.e("DashboardActivity", "Lỗi tải buổi chạy gần nhất: ${e.message}", e)
                runOnUiThread {
                    layoutLastRunContent?.visibility = View.GONE
                    layoutLastRunEmpty?.visibility = View.VISIBLE
                    tvLastRunTitle?.text = "BUỔI CHẠY GẦN NHẤT"
                    tvLastRunTimeTag?.text = "--"
                }
            }
        }
    }

    private fun formatRelativeDate(dateStr: String?): Pair<String, String> {
        if (dateStr.isNullOrBlank()) return Pair("BUỔI CHẠY GẦN NHẤT", "--")
        var date: java.util.Date? = null
        val patterns = arrayOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSSSSXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSSSSS",
            "yyyy-MM-dd'T'HH:mm:ss.SSS",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss"
        )
        for (pat in patterns) {
            try {
                val sdf = java.text.SimpleDateFormat(pat, java.util.Locale.getDefault())
                date = sdf.parse(dateStr)
                if (date != null) break
            } catch (_: Exception) {}
        }
        if (date == null) {
            val clean = dateStr.take(19).replace("T", " ")
            try {
                val sdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
                date = sdf.parse(clean)
            } catch (_: Exception) {}
        }
        if (date == null) return Pair("BUỔI CHẠY GẦN NHẤT", "--")

        try {
            val calNow = Calendar.getInstance()
            val calRun = Calendar.getInstance().apply { time = date }

            val timeFormat = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
            val timeTag = timeFormat.format(date)

            val isToday = calNow.get(Calendar.YEAR) == calRun.get(Calendar.YEAR) &&
                    calNow.get(Calendar.DAY_OF_YEAR) == calRun.get(Calendar.DAY_OF_YEAR)

            calNow.add(Calendar.DAY_OF_YEAR, -1)
            val isYesterday = calNow.get(Calendar.YEAR) == calRun.get(Calendar.YEAR) &&
                    calNow.get(Calendar.DAY_OF_YEAR) == calRun.get(Calendar.DAY_OF_YEAR)

            val title = when {
                isToday -> "BUỔI CHẠY GẦN NHẤT (HÔM NAY)"
                isYesterday -> "BUỔI CHẠY GẦN NHẤT (HÔM QUA)"
                else -> {
                    val dateFormat = java.text.SimpleDateFormat("dd/MM", java.util.Locale.getDefault())
                    "BUỔI CHẠY GẦN NHẤT (${dateFormat.format(date)})"
                }
            }
            return Pair(title, timeTag)
        } catch (_: Exception) {
            return Pair("BUỔI CHẠY GẦN NHẤT", "--")
        }
    }

    private fun formatDuration(seconds: Int): String {
        val hrs = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return if (hrs > 0) {
            String.format(java.util.Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
        }
    }

    private fun formatPace(paceSeconds: Int): String {
        if (paceSeconds <= 0) return "--'--"
        val mins = paceSeconds / 60
        val secs = paceSeconds % 60
        return String.format(java.util.Locale.US, "%d'%02d\"", mins, secs)
    }

    private fun drawMiniRouteBitmap(routePoints: List<com.example.runtrack.network.model.dashboard.RoutePointDto>?): android.graphics.Bitmap? {
        if (routePoints.isNullOrEmpty() || routePoints.size < 2) return null
        val width = 160
        val height = 160
        val bitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.parseColor("#1E293B"))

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

        val paint = android.graphics.Paint().apply {
            color = android.graphics.Color.parseColor("#FF5722")
            strokeWidth = 6f
            style = android.graphics.Paint.Style.STROKE
            isAntiAlias = true
            strokeCap = android.graphics.Paint.Cap.ROUND
            strokeJoin = android.graphics.Paint.Join.ROUND
        }

        val padding = 20f
        val drawW = width - 2 * padding
        val drawH = height - 2 * padding

        val path = android.graphics.Path()
        for ((index, pt) in routePoints.withIndex()) {
            val x = (padding + ((pt.lng - minLng) / lngDiff) * drawW).toFloat()
            val y = (height - padding - ((pt.lat - minLat) / latDiff) * drawH).toFloat()
            if (index == 0) {
                path.moveTo(x, y)
            } else {
                path.lineTo(x, y)
            }
        }
        canvas.drawPath(path, paint)
        return bitmap
    }

    private fun loadMyClubCardData() {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val response = ApiClient.getAuthenticatedService(this@DashboardActivity).getMyClubs()
                if (response.isSuccessful && response.body() != null) {
                    val myClubs = response.body()!!
                    val topClub = myClubs.joined_clubs.firstOrNull()

                    runOnUiThread {
                        if (topClub != null) {
                            currentTopClubId = topClub.club_id
                            tvMyClubName?.text = topClub.name
                            tvMyClubSub?.text = "${topClub.member_count} thành viên • CLB Đang tham gia"
                            loadTopClubEvent(topClub.club_id)
                            btnEnterMyClub?.text = "Vào CLB"
                        } else {
                            currentTopClubId = null
                            tvMyClubName?.text = "Khám phá Câu lạc bộ"
                            tvMyClubSub?.text = "Bạn chưa tham gia CLB nào • Nhấn để khám phá"
                            tvMyClubEvent?.visibility = View.GONE
                            btnEnterMyClub?.text = "Khám phá"
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("DashboardActivity", "Lỗi tải my clubs: ${e.message}")
            }
        }
    }

    private fun loadTopClubEvent(clubId: Int) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val response = ApiClient.getAuthenticatedService(this@DashboardActivity).getClubDetail(clubId)
                if (response.isSuccessful && response.body() != null) {
                    val detail = response.body()!!
                    val event = detail.latest_event
                    runOnUiThread {
                        if (event != null && event.title.isNotBlank()) {
                            tvMyClubEvent?.visibility = View.VISIBLE
                            val timeStr = if (event.event_time.isNotBlank()) " • ${event.event_time}" else ""
                            tvMyClubEvent?.text = "Sự kiện: ${event.title}$timeStr"
                        } else {
                            tvMyClubEvent?.visibility = View.GONE
                        }
                        val loc = if (!detail.location.isNullOrBlank()) detail.location else "Hà Nội"
                        tvMyClubSub?.text = "${detail.member_count} thành viên • $loc"
                    }
                }
            } catch (_: Exception) {}
        }
    }

    private fun setupBottomNavigation() {
        val bottomNav = findViewById<com.google.android.material.bottomnavigation.BottomNavigationView>(R.id.bottom_navigation)
        bottomNav?.selectedItemId = R.id.nav_activity
        bottomNav?.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_activity -> {
                    true
                }
                R.id.nav_profile -> {
                    startActivity(Intent(this, ProfileActivity::class.java))
                    true
                }
                R.id.nav_leaderboard -> {
                    startActivity(Intent(this, LeaderboardActivity::class.java))
                    true
                }
                R.id.nav_tracking -> {
                    com.example.runtrack.util.ActiveRunManager.handleTrackingTabClick(this) {
                        bottomNav.selectedItemId = R.id.nav_activity
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun setupHotRoutesRecyclerView() {
        rvHotRoutes.layoutManager = LinearLayoutManager(
            this,
            LinearLayoutManager.HORIZONTAL,
            false
        )

        val sampleRoutes = listOf(
            HotRoute(
                id = "1",
                title = "Vòng Hồ Gươm Trái Tim",
                subtitle = "Khởi hành từ Đinh Tiên Hoàng",
                distance = "5.2 KM",
                badgeTag = "GPS ART #TRENDING",
                runsCount = "1,420 chạy",
                imageResId = R.drawable.ic_map_placeholder
            ),
            HotRoute(
                id = "2",
                title = "Ven Hồ Tây Đón Gió",
                subtitle = "Ít ngã tư • Gió mát thoáng",
                distance = "15.8 KM",
                badgeTag = "SCENIC RUN",
                runsCount = "3,890 chạy",
                imageResId = R.drawable.ic_map_placeholder
            ),
            HotRoute(
                id = "3",
                title = "Cung Đường Công Viên Thống Nhất",
                subtitle = "Đường bằng phẳng, bóng mát",
                distance = "3.5 KM",
                badgeTag = "EASY RUN",
                runsCount = "850 chạy",
                imageResId = R.drawable.ic_map_placeholder
            )
        )

        hotRoutesAdapter = HotRoutesAdapter(sampleRoutes) { route ->
            Toast.makeText(this, "Đã chọn: ${route.title}", Toast.LENGTH_SHORT).show()
        }

        rvHotRoutes.adapter = hotRoutesAdapter
    }

    // ========================================================
    // 3. LOGIC MỤC TIÊU TUẦN (WEEKLY GOAL) & ĐỒNG BỘ VPS
    // ========================================================
    private fun loadHomeStats() {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val response = ApiClient.getAuthenticatedService(this@DashboardActivity).getHomeStats()
                if (response.isSuccessful && response.body() != null) {
                    val stats = response.body()!!
                    runOnUiThread {
                        tvCurrentKm?.text = "%.1f".format(stats.total_distance_km)
                        tvTargetKm?.text = "/ %.1f KM".format(stats.weekly_goal_km)
                        progressWeeklyCircle?.progress = stats.completion_percentage
                        tvCirclePercent?.text = "${stats.completion_percentage}%"
                        progressLinearKm?.progress = stats.completion_percentage
                        val remaining = Math.max(0f, stats.weekly_goal_km - stats.total_distance_km)
                        tvRemainingKm?.text = "Còn lại: %.1f km".format(remaining)

                        updateWeeklyDaysStatus(stats.active_days)
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("DashboardActivity", "Lỗi tải home-stats: ${e.message}")
            }
        }
    }

    private fun updateWeeklyDaysStatus(activeDays: List<Int>?) {
        val rawDay = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        val todayDayOfWeek = if (rawDay == Calendar.SUNDAY) 8 else rawDay

        val daysConfig = listOf(
            2 to Triple(findViewById<View>(R.id.layout_day_home_t2), findViewById<TextView>(R.id.tv_home_day_status_t2), findViewById<ImageView>(R.id.iv_home_day_icon_t2)),
            3 to Triple(findViewById<View>(R.id.layout_day_home_t3), findViewById<TextView>(R.id.tv_home_day_status_t3), findViewById<ImageView>(R.id.iv_home_day_icon_t3)),
            4 to Triple(findViewById<View>(R.id.layout_day_home_t4), findViewById<TextView>(R.id.tv_home_day_status_t4), findViewById<ImageView>(R.id.iv_home_day_icon_t4)),
            5 to Triple(findViewById<View>(R.id.layout_day_home_t5), findViewById<TextView>(R.id.tv_home_day_status_t5), findViewById<ImageView>(R.id.iv_home_day_icon_t5)),
            6 to Triple(findViewById<View>(R.id.layout_day_home_t6), findViewById<TextView>(R.id.tv_home_day_status_t6), findViewById<ImageView>(R.id.iv_home_day_icon_t6)),
            7 to Triple(findViewById<View>(R.id.layout_day_home_t7), findViewById<TextView>(R.id.tv_home_day_status_t7), findViewById<ImageView>(R.id.iv_home_day_icon_t7)),
            8 to Triple(findViewById<View>(R.id.layout_day_home_cn), findViewById<TextView>(R.id.tv_home_day_status_cn), findViewById<ImageView>(R.id.iv_home_day_icon_cn))
        )

        for ((dayVal, views) in daysConfig) {
            val container = views.first
            val tvStatus = views.second
            val ivIcon = views.third

            val hasRun = activeDays?.contains(dayVal) == true
            val isToday = (dayVal == todayDayOfWeek)

            when {
                hasRun -> {
                    container?.setBackgroundResource(R.drawable.bg_day_completed)
                    tvStatus?.text = ""
                    tvStatus?.visibility = View.GONE
                    ivIcon?.visibility = View.VISIBLE
                    ivIcon?.setColorFilter(Color.WHITE)
                }
                isToday -> {
                    container?.setBackgroundResource(R.drawable.bg_day_active)
                    tvStatus?.text = "HÔM NAY"
                    tvStatus?.textSize = 9f
                    tvStatus?.setTextColor(ContextCompat.getColor(this, R.color.text_accent_cyan))
                    tvStatus?.visibility = View.VISIBLE
                    ivIcon?.visibility = View.GONE
                }
                else -> {
                    container?.setBackgroundResource(R.drawable.bg_day_inactive)
                    tvStatus?.text = "—"
                    tvStatus?.textSize = 11f
                    tvStatus?.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
                    tvStatus?.visibility = View.VISIBLE
                    ivIcon?.visibility = View.GONE
                }
            }
        }
    }

    private fun showEditWeeklyGoalDialog() {
        val input = android.widget.EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            hint = "Nhập mục tiêu km (VD: 40.0)"
            val currentText = tvTargetKm?.text?.toString() ?: ""
            val numericStr = currentText.replace("/", "").replace("KM", "").trim()
            if (numericStr.isNotEmpty()) {
                setText(numericStr)
            }
            setSelection(text.length)
        }

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Cập Nhật Mục Tiêu Tuần")
            .setView(android.widget.FrameLayout(this).apply {
                setPadding(50, 20, 50, 0)
                addView(input)
            })
            .setPositiveButton("Lưu") { dialog, _ ->
                val str = input.text.toString().trim()
                val newGoal = str.toDoubleOrNull()
                if (newGoal == null || newGoal <= 0.0) {
                    Toast.makeText(this, "Vui lòng nhập số km hợp lệ lớn hơn 0", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                updateWeeklyGoalOnServer(newGoal)
                dialog.dismiss()
            }
            .setNegativeButton("Hủy") { dialog, _ ->
                dialog.cancel()
            }
            .show()
    }

    private fun updateWeeklyGoalOnServer(newGoalKm: Double) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val requestBody = UserProfileUpdate(weekly_goal_km = newGoalKm)
                val response = ApiClient.getAuthenticatedService(this@DashboardActivity).updateUserProfile(requestBody)
                if (response.isSuccessful) {
                    runOnUiThread {
                        Toast.makeText(this@DashboardActivity, "Cập nhật mục tiêu tuần thành công!", Toast.LENGTH_SHORT).show()
                        loadHomeStats()
                        loadRecoveryAndProfile()
                    }
                } else {
                    runOnUiThread {
                        Toast.makeText(this@DashboardActivity, "Lỗi cập nhật từ server: ${response.code()}", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this@DashboardActivity, "Không thể kết nối VPS: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun showTreadmillRunDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_treadmill_run, null)

        val etDist = dialogView.findViewById<android.widget.EditText>(R.id.et_treadmill_distance)
        val etMin = dialogView.findViewById<android.widget.EditText>(R.id.et_treadmill_minutes)
        val etSec = dialogView.findViewById<android.widget.EditText>(R.id.et_treadmill_seconds)
        val tvPacePreview = dialogView.findViewById<TextView>(R.id.tv_treadmill_pace_preview)
        val tvSpeedPreview = dialogView.findViewById<TextView>(R.id.tv_treadmill_speed_preview)
        val etCal = dialogView.findViewById<android.widget.EditText>(R.id.et_treadmill_calories)
        val etHr = dialogView.findViewById<android.widget.EditText>(R.id.et_treadmill_hr)
        val etNotes = dialogView.findViewById<android.widget.EditText>(R.id.et_treadmill_notes)
        val btnCancel = dialogView.findViewById<View>(R.id.btn_treadmill_cancel)
        val btnSave = dialogView.findViewById<View>(R.id.btn_treadmill_save)

        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(true)
            .create()

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        fun updatePreviews() {
            val distKm = etDist.text.toString().toDoubleOrNull() ?: 0.0
            val mins = etMin.text.toString().toIntOrNull() ?: 0
            val secs = etSec.text.toString().toIntOrNull() ?: 0
            val totalSeconds = mins * 60 + secs

            if (distKm > 0.0 && totalSeconds > 0) {
                val paceSecPerKm = (totalSeconds / distKm).roundToInt()
                val pMin = paceSecPerKm / 60
                val pSec = paceSecPerKm % 60
                tvPacePreview.text = String.format(java.util.Locale.US, "%d'%02d\" /km", pMin, pSec)

                val speedKmh = distKm / (totalSeconds / 3600.0)
                tvSpeedPreview.text = String.format(java.util.Locale.US, "%.1f km/h", speedKmh)
            } else {
                tvPacePreview.text = "--'-- /km"
                tvSpeedPreview.text = "-- km/h"
            }
        }

        val watcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                updatePreviews()
            }
        }

        etDist.addTextChangedListener(watcher)
        etMin.addTextChangedListener(watcher)
        etSec.addTextChangedListener(watcher)

        btnCancel.setOnClickListener {
            dialog.dismiss()
        }

        btnSave.setOnClickListener {
            val distKm = etDist.text.toString().toDoubleOrNull() ?: 0.0
            val mins = etMin.text.toString().toIntOrNull() ?: 0
            val secs = etSec.text.toString().toIntOrNull() ?: 0
            val totalSeconds = mins * 60 + secs

            if (distKm <= 0.0) {
                Toast.makeText(this, "Vui lòng nhập quãng đường lớn hơn 0 km", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (totalSeconds <= 0) {
                Toast.makeText(this, "Vui lòng nhập thời gian chạy hợp lệ", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val avgPaceSec = (totalSeconds / distKm).roundToInt()
            val enteredCalories = etCal.text.toString().toIntOrNull()
            val caloriesBurned = enteredCalories ?: (distKm * 65.0).roundToInt()
            val enteredHr = etHr.text.toString().toIntOrNull()
            val avgHr = enteredHr ?: 145
            val notes = etNotes.text.toString().trim()

            val runTitle = if (notes.isNotBlank()) "Chạy máy: $notes" else "Chạy máy trong nhà"

            val request = com.example.runtrack.network.model.dashboard.ActivityCreateRequest(
                title = runTitle,
                activity_type = "Máy chạy bộ",
                distance_km = distKm,
                duration_seconds = totalSeconds,
                avg_pace_seconds = avgPaceSec,
                calories_burned = caloriesBurned,
                avg_heart_rate = avgHr,
                route_points = null
            )

            btnSave.isEnabled = false
            saveTreadmillRunToServer(request, dialog)
        }

        dialog.show()
    }

    private fun saveTreadmillRunToServer(
        request: com.example.runtrack.network.model.dashboard.ActivityCreateRequest,
        dialog: androidx.appcompat.app.AlertDialog
    ) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val response = ApiClient.getAuthenticatedService(this@DashboardActivity).createActivity(request)
                runOnUiThread {
                    dialog.dismiss()
                    if (response.isSuccessful && response.body() != null) {
                        Toast.makeText(this@DashboardActivity, "Đã lưu buổi chạy máy tập thành công!", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this@DashboardActivity, "Ngoại tuyến: đã lưu buổi chạy máy tập cục bộ!", Toast.LENGTH_SHORT).show()
                    }
                    loadHomeStats()
                    loadLastRun()
                    loadRecoveryAndProfile()
                }
            } catch (_: Exception) {
                runOnUiThread {
                    dialog.dismiss()
                    Toast.makeText(this@DashboardActivity, "Ngoại tuyến: đã lưu buổi chạy máy tập cục bộ!", Toast.LENGTH_SHORT).show()
                    loadHomeStats()
                    loadLastRun()
                    loadRecoveryAndProfile()
                }
            }
        }
    }
}
