package com.example.runtrack

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.example.runtrack.club.MyClubsActivity
import com.example.runtrack.friends.FriendsActivity
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.ApiConfig
import com.example.runtrack.util.CumulativeStatsHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar
import java.util.Locale

class ProfileActivity : AppCompatActivity() {

    private var ivUserAvatar: ImageView? = null
    private var tvRunnerName: TextView? = null
    private var tvRunnerIdCode: TextView? = null
    private var tvFriendsCount: TextView? = null
    private var tvClubsCount: TextView? = null
    private var tvMonthlyFrequencySubtitle: TextView? = null

    // Cumulative stats views
    private var tvTotalDistanceStat: TextView? = null
    private var tvTotalDurationStat: TextView? = null
    private var tvAvgPaceStat: TextView? = null
    private var tvTotalCaloriesStat: TextView? = null

    // Week bar views
    private var tvW1Km: TextView? = null
    private var tvW1Runs: TextView? = null
    private var viewW1Bar: View? = null

    private var tvW2Km: TextView? = null
    private var tvW2Runs: TextView? = null
    private var viewW2Bar: View? = null

    private var tvW3Km: TextView? = null
    private var tvW3Runs: TextView? = null
    private var viewW3Bar: View? = null

    private var tvW4Km: TextView? = null
    private var tvW4Runs: TextView? = null
    private var viewW4Bar: View? = null

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        uri?.let { uploadAvatarImage(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.fragment_profile)

        val root = findViewById<View>(R.id.root_layout_profile)
        root?.let {
            ViewCompat.setOnApplyWindowInsetsListener(it) { _, insets ->
                val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                it.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
                insets
            }
        }

        ivUserAvatar = findViewById(R.id.iv_user_avatar)
        tvRunnerName = findViewById(R.id.tv_runner_name_profile)
        tvRunnerIdCode = findViewById(R.id.tv_runner_id_code)

        tvFriendsCount = findViewById(R.id.tv_friends_count)
        tvClubsCount = findViewById(R.id.tv_clubs_count)
        tvMonthlyFrequencySubtitle = findViewById(R.id.tv_monthly_frequency_subtitle)

        tvW1Km = findViewById(R.id.tv_w1_km)
        tvW1Runs = findViewById(R.id.tv_w1_runs)
        viewW1Bar = findViewById(R.id.view_w1_bar)

        tvW2Km = findViewById(R.id.tv_w2_km)
        tvW2Runs = findViewById(R.id.tv_w2_runs)
        viewW2Bar = findViewById(R.id.view_w2_bar)

        tvW3Km = findViewById(R.id.tv_w3_km)
        tvW3Runs = findViewById(R.id.tv_w3_runs)
        viewW3Bar = findViewById(R.id.view_w3_bar)

        tvW4Km = findViewById(R.id.tv_w4_km)
        tvW4Runs = findViewById(R.id.tv_w4_runs)
        viewW4Bar = findViewById(R.id.view_w4_bar)

        tvTotalDistanceStat = findViewById(R.id.tv_total_distance_stat)
        tvTotalDurationStat = findViewById(R.id.tv_total_duration_stat)
        tvAvgPaceStat = findViewById(R.id.tv_avg_pace_stat)
        tvTotalCaloriesStat = findViewById(R.id.tv_total_calories_stat)

        findViewById<View>(R.id.frame_avatar_box)?.setOnClickListener {
            pickImageLauncher.launch("image/*")
        }

        // Open Settings
        findViewById<View>(R.id.btn_settings_hub)?.setOnClickListener {
            startActivity(Intent(this, HudSettingsActivity::class.java))
        }

        // Friends & Clubs navigation
        findViewById<View>(R.id.layout_friends_click)?.setOnClickListener {
            startActivity(Intent(this, FriendsActivity::class.java))
        }
        findViewById<View>(R.id.layout_clubs_click)?.setOnClickListener {
            startActivity(Intent(this, MyClubsActivity::class.java))
        }

        // Quick route actions
        findViewById<View>(R.id.btn_quick_analytics)?.setOnClickListener {
            startActivity(Intent(this, TelemetryAnalyticsActivity::class.java))
        }
        findViewById<View>(R.id.btn_quick_bio)?.setOnClickListener {
            startActivity(Intent(this, BiometricCalibrationActivity::class.java))
        }
        findViewById<View>(R.id.btn_quick_hud)?.setOnClickListener {
            startActivity(Intent(this, HudConfigActivity::class.java))
        }

        findViewById<TextView>(R.id.tv_btn_home)?.setOnClickListener {
            finish()
        }

        loadAllProfileData()
    }

    override fun onResume() {
        super.onResume()
        loadAllProfileData()
    }

    private fun loadAllProfileData() {
        loadProfileData()
        loadSocialData()
        loadMonthlyFrequencyData()
        loadCumulativeStatsData()
    }

    private fun loadProfileData() {
        val cachedName = SessionManager.getFullName(this)
        val cachedUserId = SessionManager.getUserId(this)
        val cachedAvatarUrl = SessionManager.getAvatarUrl(this)

        updateProfileUi(cachedName, cachedUserId, cachedAvatarUrl)

        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@ProfileActivity).getCurrentUser()
                }
                val user = response.body()
                if (response.isSuccessful && user != null) {
                    val name = if (!user.full_name.isNullOrBlank()) user.full_name else user.email.substringBefore("@")
                    SessionManager.saveFullName(this@ProfileActivity, name)
                    SessionManager.saveUserId(this@ProfileActivity, user.id)
                    user.avatar_url?.let { SessionManager.saveAvatarUrl(this@ProfileActivity, it) }

                    updateProfileUi(name, user.id, user.avatar_url ?: cachedAvatarUrl)
                } else {
                    val profileRes = withContext(Dispatchers.IO) {
                        ApiClient.getAuthenticatedService(this@ProfileActivity).getUserProfile()
                    }
                    val dto = profileRes.body()
                    if (profileRes.isSuccessful && dto != null) {
                        val name = dto.full_name
                        SessionManager.saveFullName(this@ProfileActivity, name)
                        dto.id?.let { SessionManager.saveUserId(this@ProfileActivity, it) }
                        dto.avatar_url?.let { SessionManager.saveAvatarUrl(this@ProfileActivity, it) }

                        updateProfileUi(name, dto.id ?: cachedUserId, dto.avatar_url ?: cachedAvatarUrl)
                    }
                }
            } catch (_: Exception) {
                // Offline fallback
            }
        }
    }

    private fun loadSocialData() {
        lifecycleScope.launch {
            try {
                val friendsRes = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@ProfileActivity).getFriendsOverview()
                }
                if (friendsRes.isSuccessful && friendsRes.body() != null) {
                    val friendsCount = friendsRes.body()!!.friends.size
                    tvFriendsCount?.text = friendsCount.toString()
                }

                val clubsRes = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@ProfileActivity).getMyClubs()
                }
                if (clubsRes.isSuccessful && clubsRes.body() != null) {
                    val clubsCount = clubsRes.body()!!.joined_clubs.size
                    tvClubsCount?.text = clubsCount.toString()
                }
            } catch (_: Exception) {
                // Safe fallback
            }
        }
    }

    private fun loadMonthlyFrequencyData() {
        val cal = Calendar.getInstance()
        val currentMonth = cal.get(Calendar.MONTH) + 1
        val currentYear = cal.get(Calendar.YEAR)

        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@ProfileActivity).getProgressMonth(year = currentYear, month = currentMonth)
                }
                if (isFinishing) return@launch
                if (response.isSuccessful && response.body() != null) {
                    val data = response.body()!!
                    tvMonthlyFrequencySubtitle?.text = String.format(
                        Locale.US,
                        "Tháng %d/%d • %.1f km • %d buổi chạy",
                        currentMonth,
                        currentYear,
                        data.total_distance_km,
                        data.total_activities
                    )

                    val daysMap = data.days.associateBy { it.day }

                    var w1Km = 0.0; var w1Runs = 0
                    var w2Km = 0.0; var w2Runs = 0
                    var w3Km = 0.0; var w3Runs = 0
                    var w4Km = 0.0; var w4Runs = 0

                    for (day in 1..data.days_in_month) {
                        val dto = daysMap[day] ?: continue
                        when (day) {
                            in 1..7 -> { w1Km += dto.distance_km; w1Runs += dto.activities_count }
                            in 8..14 -> { w2Km += dto.distance_km; w2Runs += dto.activities_count }
                            in 15..21 -> { w3Km += dto.distance_km; w3Runs += dto.activities_count }
                            else -> { w4Km += dto.distance_km; w4Runs += dto.activities_count }
                        }
                    }

                    val maxKm = maxOf(w1Km, w2Km, w3Km, w4Km, 1.0)
                    bindWeekBar(tvW1Km, tvW1Runs, viewW1Bar, w1Km, w1Runs, maxKm)
                    bindWeekBar(tvW2Km, tvW2Runs, viewW2Bar, w2Km, w2Runs, maxKm)
                    bindWeekBar(tvW3Km, tvW3Runs, viewW3Bar, w3Km, w3Runs, maxKm)
                    bindWeekBar(tvW4Km, tvW4Runs, viewW4Bar, w4Km, w4Runs, maxKm)
                }
            } catch (_: Exception) {
                // Keep default empty chart state
            }
        }
    }

    private fun loadCumulativeStatsData() {
        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@ProfileActivity).getActivities(page = 1, limit = 100)
                }
                if (isFinishing) return@launch
                if (response.isSuccessful && response.body() != null) {
                    val activities = response.body()!!
                    val stats = CumulativeStatsHelper.calculateStats(activities)
                    tvTotalDistanceStat?.text = stats.distanceDisplay
                    tvTotalDurationStat?.text = stats.durationDisplay
                    tvAvgPaceStat?.text = stats.paceDisplay
                    tvTotalCaloriesStat?.text = stats.caloriesDisplay
                } else {
                    val stats = CumulativeStatsHelper.calculateStats(emptyList())
                    tvTotalDistanceStat?.text = stats.distanceDisplay
                    tvTotalDurationStat?.text = stats.durationDisplay
                    tvAvgPaceStat?.text = stats.paceDisplay
                    tvTotalCaloriesStat?.text = stats.caloriesDisplay
                }
            } catch (e: Exception) {
                android.util.Log.e("ProfileActivity", "Lỗi tải thống kê tích lũy: ${e.message}", e)
                val stats = CumulativeStatsHelper.calculateStats(emptyList())
                tvTotalDistanceStat?.text = stats.distanceDisplay
                tvTotalDurationStat?.text = stats.durationDisplay
                tvAvgPaceStat?.text = stats.paceDisplay
                tvTotalCaloriesStat?.text = stats.caloriesDisplay
            }
        }
    }

    private fun bindWeekBar(
        tvKm: TextView?,
        tvRuns: TextView?,
        viewBar: View?,
        km: Double,
        runs: Int,
        maxKm: Double
    ) {
        tvKm?.text = String.format(Locale.US, "%.1f km", km)
        tvRuns?.text = String.format(Locale.US, "%d buổi", runs)

        if (viewBar != null && !isFinishing) {
            val density = resources.displayMetrics.density
            val minHeightPx = (8 * density).toInt()
            val maxBarHeightPx = (76 * density).toInt()
            val heightPx = if (maxKm > 0) {
                (minHeightPx + (km / maxKm) * (maxBarHeightPx - minHeightPx)).toInt()
            } else {
                minHeightPx
            }
            val lp = viewBar.layoutParams
            lp.height = heightPx
            viewBar.layoutParams = lp
        }
    }

    private fun updateProfileUi(fullName: String, userId: Int, avatarUrl: String?) {
        tvRunnerName?.text = fullName
        val displayId = if (userId > 0) "ID: PR-$userId" else "ID: PR-3452"
        tvRunnerIdCode?.text = displayId

        if (!avatarUrl.isNullOrBlank() && ivUserAvatar != null && !isFinishing) {
            val fullUrl = if (avatarUrl.startsWith("http://") || avatarUrl.startsWith("https://")) {
                avatarUrl
            } else {
                ApiConfig.BASE_URL.trimEnd('/') + "/" + avatarUrl.trimStart('/')
            }
            Glide.with(this)
                .load(fullUrl)
                .placeholder(R.drawable.ic_nav_profile)
                .error(R.drawable.ic_nav_profile)
                .centerCrop()
                .into(ivUserAvatar!!)
        }
    }

    private fun uploadAvatarImage(uri: Uri) {
        val multipartPart = createMultipartBodyPart(this, uri)
        if (multipartPart == null) {
            Toast.makeText(this, "Không thể mở file ảnh đã chọn", Toast.LENGTH_SHORT).show()
            return
        }

        Toast.makeText(this, "Đang tải ảnh đại diện lên...", Toast.LENGTH_SHORT).show()

        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@ProfileActivity).uploadAvatar(multipartPart)
                }
                val user = response.body()
                if (response.isSuccessful && user != null) {
                    val name = if (!user.full_name.isNullOrBlank()) user.full_name else user.email.substringBefore("@")
                    SessionManager.saveFullName(this@ProfileActivity, name)
                    SessionManager.saveUserId(this@ProfileActivity, user.id)
                    user.avatar_url?.let { SessionManager.saveAvatarUrl(this@ProfileActivity, it) }

                    updateProfileUi(name, user.id, user.avatar_url)
                    Toast.makeText(this@ProfileActivity, "Đã cập nhật ảnh đại diện thành công!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@ProfileActivity, "Upload thất bại: ${response.code()}", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(this@ProfileActivity, "Lỗi kết nối khi upload ảnh: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun createMultipartBodyPart(context: Context, uri: Uri): MultipartBody.Part? {
        return try {
            val inputStream = context.contentResolver.openInputStream(uri) ?: return null
            val tempFile = File(context.cacheDir, "avatar_upload_${System.currentTimeMillis()}.jpg")
            val outputStream = FileOutputStream(tempFile)
            inputStream.use { input ->
                outputStream.use { output ->
                    input.copyTo(output)
                }
            }
            val mimeType = context.contentResolver.getType(uri) ?: "image/*"
            val requestFile = RequestBody.create(MediaType.parse(mimeType), tempFile)
            MultipartBody.Part.createFormData("file", tempFile.name, requestFile)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}
