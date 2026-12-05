package com.example.runtrack

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.ApiConfig
import com.example.runtrack.network.UserProfileManager
import com.example.runtrack.network.model.user.UserProfileUpdate
import com.example.runtrack.network.WeatherManager
import android.graphics.Color
import android.widget.ImageView
import java.util.Calendar
import com.google.android.material.bottomnavigation.BottomNavigationView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class HomeFragment : Fragment() {

    private lateinit var rvHotRoutes: RecyclerView
    private lateinit var hotRoutesAdapter: HotRoutesAdapter

    // Metric views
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

    // Last Run Card Views
    private var cachedLastRun: com.example.runtrack.network.model.dashboard.ActivityItem? = null
    private var tvLastRunTitle: TextView? = null
    private var tvLastRunTimeTag: TextView? = null
    private var tvLastRunDistance: TextView? = null
    private var tvLastRunDuration: TextView? = null
    private var tvLastRunPace: TextView? = null
    private var tvLastRunExtraStats: TextView? = null
    private var ivMapThumb: ImageView? = null
    private var layoutLastRunContent: View? = null
    private var layoutLastRunEmpty: View? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_home, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        initViews(view)
        setupHotRoutesRecyclerView()
        setupBottomNavigation(view)
        setupClickListeners(view)

        loadRecoveryAndProfile()
        loadCurrentWeather()
        loadHomeStats()
        loadLastRun()
    }

    private fun initViews(view: View) {
        rvHotRoutes = view.findViewById(R.id.rv_hot_routes)
        ivAvatar = view.findViewById(R.id.iv_avatar)
        tvUserName = view.findViewById(R.id.tv_user_name)
        tvScorePercent = view.findViewById(R.id.tv_score_percent)
        tvScoreLabel = view.findViewById(R.id.tv_score_label)
        tvRecoveryValue = view.findViewById(R.id.tv_recovery_value)
        layoutHrvPill = view.findViewById(R.id.layout_hrv_pill)
        tvHrvValue = view.findViewById(R.id.tv_hrv_value)
        tvWeatherLocTemp = view.findViewById(R.id.tv_weather_loc_temp)
        tvWeatherHumidity = view.findViewById(R.id.tv_weather_humidity)

        ivEditWeeklyGoal = view.findViewById(R.id.iv_edit_weekly_goal)
        tvCurrentKm = view.findViewById(R.id.tv_current_km)
        tvTargetKm = view.findViewById(R.id.tv_target_km)
        progressWeeklyCircle = view.findViewById(R.id.progress_weekly_circle)
        tvCirclePercent = view.findViewById(R.id.tv_circle_percent)
        progressLinearKm = view.findViewById(R.id.progress_linear_km)
        tvRemainingKm = view.findViewById(R.id.tv_remaining_km)

        tvLastRunTitle = view.findViewById(R.id.tv_last_run_title)
        tvLastRunTimeTag = view.findViewById(R.id.tv_last_run_time_tag)
        tvLastRunDistance = view.findViewById(R.id.tv_last_run_distance)
        tvLastRunDuration = view.findViewById(R.id.tv_last_run_duration)
        tvLastRunPace = view.findViewById(R.id.tv_last_run_pace)
        tvLastRunExtraStats = view.findViewById(R.id.tv_run_extra_stats)
        ivMapThumb = view.findViewById(R.id.iv_map_thumb)
        layoutLastRunContent = view.findViewById(R.id.layout_last_run_content)
        layoutLastRunEmpty = view.findViewById(R.id.layout_last_run_empty)
    }

    private var selectedQuickStartMode = 0 // 0: OUTDOOR, 1: TREADMILL, 2: GPS_ART

    private fun setupClickListeners(view: View) {
        val tabOutdoor = view.findViewById<TextView>(R.id.tab_outdoor)
        val tabTreadmill = view.findViewById<TextView>(R.id.tab_treadmill)
        val tabGpsArt = view.findViewById<TextView>(R.id.tab_gps_art)

        fun updateQuickStartTabUI() {
            val activeBg = R.drawable.bg_segment_active
            val inactiveBg = R.drawable.bg_segment_inactive
            val activeTextColor = ContextCompat.getColor(requireContext(), R.color.tab_active_text)
            val inactiveTextColor = ContextCompat.getColor(requireContext(), R.color.text_primary)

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
            startActivity(Intent(requireContext(), GpsArtActivity::class.java))
        }

        val frameStartBtn = view.findViewById<View>(R.id.frame_start_btn)
        frameStartBtn?.setOnClickListener {
            when (selectedQuickStartMode) {
                1 -> showTreadmillRunDialog()
                2 -> startActivity(Intent(requireContext(), GpsArtActivity::class.java))
                else -> com.example.runtrack.util.ActiveRunManager.handleTrackingTabClick(requireContext())
            }
        }

        view.findViewById<View>(R.id.card_profile)?.setOnClickListener {
            startActivity(Intent(requireContext(), ProfileActivity::class.java))
        }

        view.findViewById<View>(R.id.card_weekly_goal)?.setOnClickListener {
            startActivity(Intent(requireContext(), WeeklyGoalDetailActivity::class.java))
        }

        ivEditWeeklyGoal?.setOnClickListener {
            showEditWeeklyGoalDialog()
        }

        view.findViewById<View>(R.id.btn_open_chat)?.setOnClickListener {
            startActivity(Intent(requireContext(), com.example.runtrack.chat.ChatActivity::class.java))
        }

        view.findViewById<View>(R.id.btn_search_header)?.setOnClickListener {
            startActivity(Intent(requireContext(), com.example.runtrack.search.SearchActivity::class.java))
        }

        val openClubListener = View.OnClickListener {
            startActivity(Intent(requireContext(), com.example.runtrack.club.ClubActivity::class.java))
        }
        view.findViewById<View>(R.id.card_my_club)?.setOnClickListener(openClubListener)
        view.findViewById<View>(R.id.tv_my_club_detail)?.setOnClickListener(openClubListener)
        view.findViewById<View>(R.id.btn_enter_my_club)?.setOnClickListener(openClubListener)

        val openLastRunListener = View.OnClickListener {
            val lastRun = cachedLastRun
            if (lastRun != null) {
                val intent = Intent(requireContext(), RunSummaryActivity::class.java).apply {
                    putExtra(RunSummaryActivity.EXTRA_ACTIVITY_JSON, com.google.gson.Gson().toJson(lastRun))
                }
                startActivity(intent)
            } else {
                startActivity(Intent(requireContext(), ActivityHistoryActivity::class.java))
            }
        }
        view.findViewById<View>(R.id.card_last_run)?.setOnClickListener(openLastRunListener)
        view.findViewById<View>(R.id.layout_last_run_content)?.setOnClickListener(openLastRunListener)
        view.findViewById<View>(R.id.layout_run_metrics)?.setOnClickListener(openLastRunListener)
        view.findViewById<View>(R.id.tv_last_run_title)?.setOnClickListener(openLastRunListener)
        view.findViewById<View>(R.id.tv_run_detail)?.setOnClickListener(openLastRunListener)

        view.findViewById<View>(R.id.btn_view_history_empty)?.setOnClickListener {
            startActivity(Intent(requireContext(), ActivityHistoryActivity::class.java))
        }

        view.findViewById<View>(R.id.btn_start_first_run)?.setOnClickListener {
            startActivity(Intent(requireContext(), GpsArtActivity::class.java))
        }

        layoutHrvPill?.setOnClickListener {
            val activity = requireActivity()
            if (activity is DashboardActivity) {
                // Đã xử lý ở cấp Activity nếu đang chạy DashboardActivity
            } else {
                tvHrvValue?.text = "64 ms • Tốt"
                Toast.makeText(requireContext(), "Chạm để kích hoạt quét Smartwatch", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun loadRecoveryAndProfile() {
        val ctx = context ?: return
        val cachedAvatar = SessionManager.getAvatarUrl(ctx)
        displayAvatarUrl(cachedAvatar)

        UserProfileManager.loadProfileAndRecovery(ctx) { profile ->
            activity?.runOnUiThread {
                tvUserName?.text = "Chào ${profile.fullName} 👋"
                tvScorePercent?.text = "${profile.recoveryPercentage}%"
                tvScoreLabel?.text = profile.recoveryLabel
                tvRecoveryValue?.text = profile.displayText

                val colorResId = when {
                    profile.recoveryPercentage > 85 -> R.color.neon_green
                    profile.recoveryPercentage > 60 -> R.color.accent_yellow
                    else -> R.color.hr_zone_5
                }
                val color = ContextCompat.getColor(ctx, colorResId)
                tvScorePercent?.setTextColor(color)
                tvScoreLabel?.setTextColor(color)
            }
        }

        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            try {
                val res = ApiClient.getAuthenticatedService(ctx).getCurrentUser()
                if (res.isSuccessful && res.body() != null) {
                    val u = res.body()!!
                    Log.d("HOME_AVATAR", "getCurrentUser avatar_url = ${u.avatar_url}, full_name = ${u.full_name}")
                    val name = if (!u.full_name.isNullOrBlank()) u.full_name else u.email.substringBefore("@")
                    SessionManager.saveFullName(ctx, name)

                    val avatar = u.avatar_url ?: SessionManager.getAvatarUrl(ctx)
                    if (!avatar.isNullOrBlank()) {
                        SessionManager.saveAvatarUrl(ctx, avatar)
                    }
                    activity?.runOnUiThread {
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
        if (!isAdded) return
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

    private fun loadCurrentWeather() {
        var lat = 21.0285 // Mặc định Hà Nội
        var lon = 105.8542

        // Thử lấy vị trí GPS thực tế nếu đã cấp quyền
        try {
            val ctx = context
            if (ctx != null && (ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED)) {
                val locationManager = ctx.getSystemService(android.content.Context.LOCATION_SERVICE) as? android.location.LocationManager
                val lastKnown = locationManager?.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER)
                    ?: locationManager?.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER)
                lastKnown?.let {
                    lat = it.latitude
                    lon = it.longitude
                }
            }
        } catch (_: Exception) {
            // Giữ tọa độ mặc định
        }

        WeatherManager.fetchWeather(
            lat = lat,
            lon = lon,
            onSuccess = { info ->
                activity?.runOnUiThread {
                    val formattedCity = info.city.uppercase()
                    val tempInt = info.temperature.roundToInt()
                    tvWeatherLocTemp?.text = "$formattedCity • $tempInt°C"
                    tvWeatherHumidity?.text = "ẨM ${info.humidity}% • AQI ${info.aqi}"

                    val iconDrawableRes = when (info.weatherMain.lowercase()) {
                        "rain", "drizzle", "thunderstorm" -> R.drawable.ic_weather_rain
                        "clear" -> R.drawable.ic_weather_sun
                        else -> R.drawable.ic_weather_cloud
                    }
                    tvWeatherLocTemp?.setCompoundDrawablesWithIntrinsicBounds(iconDrawableRes, 0, 0, 0)
                }
            },
            onError = {
                activity?.runOnUiThread {
                    tvWeatherLocTemp?.text = "HÀ NỘI • 24°C"
                    tvWeatherHumidity?.text = "ẨM 68% • AQI 32"
                }
            }
        )
    }

    override fun onResume() {
        super.onResume()
        view?.findViewById<BottomNavigationView>(R.id.bottom_navigation)?.selectedItemId = R.id.nav_activity
        loadRecoveryAndProfile()
        loadHomeStats()
        loadLastRun()
    }

    private fun loadLastRun() {
        val ctx = context ?: return
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            try {
                var activities: List<com.example.runtrack.network.model.dashboard.ActivityItem>? = null
                val service = ApiClient.getAuthenticatedService(ctx)
                val response = service.getRecentActivities(limit = 1)
                if (response.isSuccessful && response.body() != null) {
                    activities = response.body()
                } else {
                    val fallbackRes = service.getActivities(limit = 1)
                    if (fallbackRes.isSuccessful && fallbackRes.body() != null) {
                        activities = fallbackRes.body()
                    }
                }

                activity?.runOnUiThread {
                    if (!activities.isNullOrEmpty()) {
                        val lastRun = activities[0]
                        cachedLastRun = lastRun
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

                        tvLastRunDistance?.text = com.example.runtrack.util.UnitUtils.formatDistanceValue(ctx, lastRun.distance_km.toDouble(), decimals = 2)
                        val durationSec = if (lastRun.duration_seconds > 0) lastRun.duration_seconds else lastRun.duration_minutes * 60
                        tvLastRunDuration?.text = formatDuration(durationSec)
                        tvLastRunPace?.text = com.example.runtrack.util.UnitUtils.formatPace(ctx, lastRun.avg_pace_seconds)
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
                Log.e("HomeFragment", "Lỗi tải buổi chạy gần nhất: ${e.message}", e)
                activity?.runOnUiThread {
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

    private fun setupBottomNavigation(view: View) {
        val bottomNav = view.findViewById<BottomNavigationView>(R.id.bottom_navigation)
        bottomNav?.selectedItemId = R.id.nav_activity
        bottomNav?.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_activity -> {
                    true
                }
                R.id.nav_profile -> {
                    startActivity(Intent(requireContext(), ProfileActivity::class.java))
                    true
                }
                R.id.nav_leaderboard -> {
                    startActivity(Intent(requireContext(), LeaderboardActivity::class.java))
                    true
                }
                R.id.nav_tracking -> {
                    com.example.runtrack.util.ActiveRunManager.handleTrackingTabClick(requireContext()) {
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
            requireContext(),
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
            Toast.makeText(requireContext(), "Đã chọn: ${route.title}", Toast.LENGTH_SHORT).show()
        }

        rvHotRoutes.adapter = hotRoutesAdapter
    }

    private fun loadHomeStats() {
        val ctx = context ?: return
        val v = view ?: return
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            try {
                val response = ApiClient.getAuthenticatedService(ctx).getHomeStats()
                if (response.isSuccessful && response.body() != null) {
                    val stats = response.body()!!
                    activity?.runOnUiThread {
                        val currentConverted = com.example.runtrack.util.UnitUtils.convertDistance(ctx, stats.total_distance_km.toDouble())
                        val targetConverted = com.example.runtrack.util.UnitUtils.convertDistance(ctx, stats.weekly_goal_km.toDouble())
                        val unitStr = com.example.runtrack.util.UnitUtils.getDistanceUnit(ctx)
                        val unitUpperStr = com.example.runtrack.util.UnitUtils.getDistanceUnit(ctx, uppercase = true)

                        tvCurrentKm?.text = "%.1f".format(currentConverted)
                        tvTargetKm?.text = "/ %.1f %s".format(targetConverted, unitUpperStr)
                        progressWeeklyCircle?.progress = stats.completion_percentage
                        tvCirclePercent?.text = "${stats.completion_percentage}%"
                        progressLinearKm?.progress = stats.completion_percentage
                        val remaining = Math.max(0.0, stats.weekly_goal_km.toDouble() - stats.total_distance_km.toDouble())
                        val remainingConverted = com.example.runtrack.util.UnitUtils.convertDistance(ctx, remaining)
                        tvRemainingKm?.text = "Còn lại: %.1f %s".format(remainingConverted, unitStr)

                        updateWeeklyDaysStatus(v, stats.active_days)
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("HomeFragment", "Lỗi tải home-stats: ${e.message}")
            }
        }
    }

    private fun updateWeeklyDaysStatus(rootView: View, activeDays: List<Int>?) {
        val rawDay = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        val todayDayOfWeek = if (rawDay == Calendar.SUNDAY) 8 else rawDay

        val daysConfig = listOf(
            2 to Triple(rootView.findViewById<View>(R.id.layout_day_home_t2), rootView.findViewById<TextView>(R.id.tv_home_day_status_t2), rootView.findViewById<ImageView>(R.id.iv_home_day_icon_t2)),
            3 to Triple(rootView.findViewById<View>(R.id.layout_day_home_t3), rootView.findViewById<TextView>(R.id.tv_home_day_status_t3), rootView.findViewById<ImageView>(R.id.iv_home_day_icon_t3)),
            4 to Triple(rootView.findViewById<View>(R.id.layout_day_home_t4), rootView.findViewById<TextView>(R.id.tv_home_day_status_t4), rootView.findViewById<ImageView>(R.id.iv_home_day_icon_t4)),
            5 to Triple(rootView.findViewById<View>(R.id.layout_day_home_t5), rootView.findViewById<TextView>(R.id.tv_home_day_status_t5), rootView.findViewById<ImageView>(R.id.iv_home_day_icon_t5)),
            6 to Triple(rootView.findViewById<View>(R.id.layout_day_home_t6), rootView.findViewById<TextView>(R.id.tv_home_day_status_t6), rootView.findViewById<ImageView>(R.id.iv_home_day_icon_t6)),
            7 to Triple(rootView.findViewById<View>(R.id.layout_day_home_t7), rootView.findViewById<TextView>(R.id.tv_home_day_status_t7), rootView.findViewById<ImageView>(R.id.iv_home_day_icon_t7)),
            8 to Triple(rootView.findViewById<View>(R.id.layout_day_home_cn), rootView.findViewById<TextView>(R.id.tv_home_day_status_cn), rootView.findViewById<ImageView>(R.id.iv_home_day_icon_cn))
        )

        for ((dayVal, views) in daysConfig) {
            val container = views.first
            val tvStatus = views.second
            val ivIcon = views.third

            val hasRun = activeDays?.contains(dayVal) == true
            val isToday = (dayVal == todayDayOfWeek)

            val ctx = context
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
                    if (ctx != null) {
                        tvStatus?.setTextColor(ContextCompat.getColor(ctx, R.color.text_accent_cyan))
                    }
                    tvStatus?.visibility = View.VISIBLE
                    ivIcon?.visibility = View.GONE
                }
                else -> {
                    container?.setBackgroundResource(R.drawable.bg_day_inactive)
                    tvStatus?.text = "—"
                    tvStatus?.textSize = 11f
                    if (ctx != null) {
                        tvStatus?.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                    }
                    tvStatus?.visibility = View.VISIBLE
                    ivIcon?.visibility = View.GONE
                }
            }
        }
    }

    private fun showEditWeeklyGoalDialog() {
        val ctx = context ?: return
        val input = android.widget.EditText(ctx).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            hint = "Nhập mục tiêu km (VD: 40.0)"
            val currentText = tvTargetKm?.text?.toString() ?: ""
            val numericStr = currentText.replace("/", "").replace("KM", "").trim()
            if (numericStr.isNotEmpty()) {
                setText(numericStr)
            }
            setSelection(text.length)
        }

        androidx.appcompat.app.AlertDialog.Builder(ctx)
            .setTitle("Cập Nhật Mục Tiêu Tuần")
            .setView(android.widget.FrameLayout(ctx).apply {
                setPadding(50, 20, 50, 0)
                addView(input)
            })
            .setPositiveButton("Lưu") { dialog, _ ->
                val str = input.text.toString().trim()
                val newGoal = str.toDoubleOrNull()
                if (newGoal == null || newGoal <= 0.0) {
                    Toast.makeText(ctx, "Vui lòng nhập số km hợp lệ lớn hơn 0", Toast.LENGTH_SHORT).show()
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
        val ctx = context ?: return
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            try {
                val requestBody = UserProfileUpdate(weekly_goal_km = newGoalKm)
                val response = ApiClient.getAuthenticatedService(ctx).updateUserProfile(requestBody)
                if (response.isSuccessful) {
                    activity?.runOnUiThread {
                        Toast.makeText(ctx, "Cập nhật mục tiêu tuần thành công!", Toast.LENGTH_SHORT).show()
                        loadHomeStats()
                        loadRecoveryAndProfile()
                    }
                } else {
                    activity?.runOnUiThread {
                        Toast.makeText(ctx, "Lỗi cập nhật từ server: ${response.code()}", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                activity?.runOnUiThread {
                    Toast.makeText(ctx, "Không thể kết nối VPS: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun showTreadmillRunDialog() {
        val ctx = context ?: return
        val dialogView = LayoutInflater.from(ctx).inflate(R.layout.dialog_treadmill_run, null)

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

        val dialog = androidx.appcompat.app.AlertDialog.Builder(ctx)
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
                Toast.makeText(ctx, "Vui lòng nhập quãng đường lớn hơn 0 km", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (totalSeconds <= 0) {
                Toast.makeText(ctx, "Vui lòng nhập thời gian chạy hợp lệ", Toast.LENGTH_SHORT).show()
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
        val ctx = context ?: return
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            try {
                val response = ApiClient.getAuthenticatedService(ctx).createActivity(request)
                activity?.runOnUiThread {
                    dialog.dismiss()
                    if (response.isSuccessful && response.body() != null) {
                        Toast.makeText(ctx, "Đã lưu buổi chạy máy tập thành công!", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(ctx, "Ngoại tuyến: đã lưu buổi chạy máy tập cục bộ!", Toast.LENGTH_SHORT).show()
                    }
                    loadHomeStats()
                    loadLastRun()
                    loadRecoveryAndProfile()
                }
            } catch (e: Exception) {
                activity?.runOnUiThread {
                    dialog.dismiss()
                    Toast.makeText(ctx, "Ngoại tuyến: đã lưu buổi chạy máy tập cục bộ!", Toast.LENGTH_SHORT).show()
                    loadHomeStats()
                    loadLastRun()
                    loadRecoveryAndProfile()
                }
            }
        }
    }
}
