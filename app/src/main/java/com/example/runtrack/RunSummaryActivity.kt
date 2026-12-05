package com.example.runtrack

import android.content.ContentValues
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.model.dashboard.ActivityItem
import com.example.runtrack.network.model.dashboard.RoutePointDto
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.OnMapReadyCallback
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.PolylineOptions
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class RunSummaryActivity : AppCompatActivity(), OnMapReadyCallback {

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

    private var googleMap: GoogleMap? = null
    private var currentActivityItem: ActivityItem? = null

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
        val mapFragment = supportFragmentManager.findFragmentById(R.id.map_container_summary) as? SupportMapFragment
            ?: SupportMapFragment.newInstance().also {
                supportFragmentManager.beginTransaction()
                    .replace(R.id.map_container_summary, it)
                    .commit()
            }
        mapFragment.getMapAsync(this)
    }

    override fun onMapReady(map: GoogleMap) {
        googleMap = map
        map.uiSettings.isZoomControlsEnabled = false
        map.uiSettings.isMapToolbarEnabled = false
        renderMapRoute()
    }

    private fun initViews() {
        val btnBack = findViewById<ImageView>(R.id.btn_back_summary)
        btnBack?.setOnClickListener { finish() }

        val btnExportGpx = findViewById<MaterialButton>(R.id.btn_export_gpx)
        btnExportGpx?.setOnClickListener {
            exportGpxFile()
        }

        val btnBackHome = findViewById<MaterialButton>(R.id.btn_back_home)
        btnBackHome?.setOnClickListener {
            val intent = Intent(this, DashboardActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            startActivity(intent)
            finish()
        }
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

    private fun loadActivityFromIntent() {
        val json = intent.getStringExtra(EXTRA_ACTIVITY_JSON)
        if (!json.isNullOrBlank()) {
            try {
                val item = Gson().fromJson(json, ActivityItem::class.java)
                if (item != null) {
                    bindActivityData(item)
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

        var routePoints: List<RoutePointDto>? = null
        val ptsJson = intent.getStringExtra(EXTRA_ROUTE_POINTS_JSON)
        if (!ptsJson.isNullOrBlank()) {
            try {
                val type = object : TypeToken<List<RoutePointDto>>() {}.type
                routePoints = Gson().fromJson(ptsJson, type)
            } catch (_: Exception) {}
        }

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
            route_points = routePoints
        )
        bindActivityData(fallbackItem)
    }

    private fun fetchActivityById(activityId: String) {
        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@RunSummaryActivity).getActivities(limit = 100)
                }
                if (response.isSuccessful && response.body() != null) {
                    val found = response.body()!!.firstOrNull { it.id == activityId }
                    if (found != null) {
                        bindActivityData(found)
                    } else {
                        Toast.makeText(this@RunSummaryActivity, "Không tìm thấy buổi chạy", Toast.LENGTH_SHORT).show()
                    }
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

        // Header and Date
        findViewById<TextView>(R.id.tv_summary_achievement_header)?.text = item.title.ifBlank { "Buổi chạy bộ" }
        findViewById<TextView>(R.id.tv_summary_achievement_sub)?.text = "${item.activity_type} • Pace ${formatPace(item.avg_pace_seconds)}/km"

        val dateStr = if (!item.start_time.isNullOrBlank()) item.start_time else (item.run_date ?: item.created_at ?: "")
        findViewById<TextView>(R.id.tv_summary_achievement_date)?.text = formatDateTime(dateStr)

        // Map Badges
        val distStr = String.format(Locale.US, "%.2f", item.distance_km)
        findViewById<TextView>(R.id.tv_badge_route_distance)?.text = "LỘ TRÌNH $distStr KM"
        findViewById<TextView>(R.id.tv_badge_route_name)?.text = item.title.uppercase()

        // 4 Grid Stats
        findViewById<TextView>(R.id.tv_summary_distance_val)?.text = distStr
        findViewById<TextView>(R.id.tv_summary_distance_sub)?.text = "📈 Hoàn thành buổi chạy ${item.activity_type}"

        val durationSec = if (item.duration_seconds > 0) item.duration_seconds else item.duration_minutes * 60
        findViewById<TextView>(R.id.tv_summary_duration_val)?.text = formatDuration(durationSec)
        findViewById<TextView>(R.id.tv_summary_duration_sub)?.text = "TỔNG THỜI GIAN: ${formatDuration(durationSec)}"

        val paceSec = if (item.avg_pace_seconds > 0) item.avg_pace_seconds else if (item.distance_km > 0) (durationSec / item.distance_km).roundToInt() else 0
        val speedKmh = if (durationSec > 0) (item.distance_km / (durationSec / 3600.0)) else 0.0
        findViewById<TextView>(R.id.tv_summary_pace_val)?.text = formatPace(paceSec)
        findViewById<TextView>(R.id.tv_summary_pace_sub)?.text = "/KM (TỐC ĐỘ ${String.format(Locale.US, "%.1f", speedKmh)} KM/H)"

        val calories = if (item.calories_burned > 0) item.calories_burned else (item.distance_km * 65).roundToInt()
        findViewById<TextView>(R.id.tv_summary_calories_val)?.text = "$calories"

        val hr = item.avg_heart_rate
        if (hr > 0) {
            findViewById<TextView>(R.id.tv_summary_hr_val)?.text = "$hr"
            findViewById<TextView>(R.id.tv_summary_hr_sub)?.text = "BPM TRUNG BÌNH"
        } else {
            findViewById<TextView>(R.id.tv_summary_hr_val)?.text = "--"
            findViewById<TextView>(R.id.tv_summary_hr_sub)?.text = "KHÔNG CÓ CẢM BIẾN"
        }

        renderMapRoute()
    }

    private fun renderMapRoute() {
        val map = googleMap ?: return
        val item = currentActivityItem ?: return
        val tvOverlay = findViewById<TextView>(R.id.tv_no_gps_overlay)
        val tvGpsStatus = findViewById<TextView>(R.id.tv_badge_gps_status)

        val pts = item.route_points
        if (!pts.isNullOrEmpty() && pts.size >= 2) {
            tvOverlay?.visibility = View.GONE
            tvGpsStatus?.text = "GPS LOCKED"

            map.clear()
            val latLngs = pts.map { LatLng(it.lat, it.lng) }
            val orangeColor = Color.parseColor("#FF5500")

            map.addPolyline(
                PolylineOptions()
                    .addAll(latLngs)
                    .color(orangeColor)
                    .width(12f)
                    .geodesic(true)
            )

            // Start marker
            map.addMarker(
                MarkerOptions()
                    .position(latLngs.first())
                    .title("Bắt đầu")
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN))
            )

            // Finish marker
            map.addMarker(
                MarkerOptions()
                    .position(latLngs.last())
                    .title("Kết thúc")
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_ORANGE))
            )

            GpsArtMapHelper.zoomToPoints(map, latLngs, paddingPx = 80)
        } else {
            map.clear()
            tvOverlay?.visibility = View.VISIBLE
            tvOverlay?.text = if (item.activity_type.lowercase().contains("máy")) {
                "Buổi chạy trên máy chạy bộ (Trong nhà)"
            } else {
                "Chưa có dữ liệu GPS lộ trình"
            }
            tvGpsStatus?.text = "NO GPS ROUTE"
        }
    }

    private fun exportGpxFile() {
        val item = currentActivityItem
        val pts = item?.route_points
        if (pts.isNullOrEmpty() || pts.size < 2) {
            Toast.makeText(this, "Buổi chạy chưa có dữ liệu GPS lộ trình để xuất file GPX.", Toast.LENGTH_LONG).show()
            return
        }

        val titleClean = (item.title.ifBlank { "RunTrack_Activity" })
            .replace(Regex("[^a-zA-Z0-9_ -]"), "")
            .replace(" ", "_")

        val timeFormatted = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
        val fileName = "RunTrack_${titleClean}_${timeFormatted}.gpx"

        val gpxContent = buildGpxXml(item, pts)

        try {
            var savedUri: Uri? = null

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val contentValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/gpx+xml")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val resolver = contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { os ->
                        os.write(gpxContent.toByteArray(Charsets.UTF_8))
                    }
                    savedUri = uri
                }
            } else {
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!downloadsDir.exists()) downloadsDir.mkdirs()
                val targetFile = File(downloadsDir, fileName)
                FileOutputStream(targetFile).use { os ->
                    os.write(gpxContent.toByteArray(Charsets.UTF_8))
                }
                savedUri = FileProvider.getUriForFile(this, "$packageName.provider", targetFile)
            }

            if (savedUri != null) {
                val root = findViewById<View>(R.id.root_layout_run_summary) ?: window.decorView
                Snackbar.make(root, "Đã xuất file GPX thành công: $fileName", Snackbar.LENGTH_LONG)
                    .setAction("CHIA SẺ") {
                        shareGpxFile(savedUri, fileName)
                    }
                    .setActionTextColor(Color.parseColor("#00E5FF"))
                    .show()
            } else {
                Toast.makeText(this, "Đã tạo file GPX: $fileName", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Lỗi khi xuất file GPX: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun shareGpxFile(uri: Uri, fileName: String) {
        try {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/gpx+xml"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Lộ trình GPX: $fileName")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(shareIntent, "Chia sẻ file GPX"))
        } catch (e: Exception) {
            Toast.makeText(this, "Không thể mở ứng dụng chia sẻ: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun buildGpxXml(item: ActivityItem, points: List<RoutePointDto>): String {
        val titleEscaped = escapeXml(item.title.ifBlank { "RunTrack Activity" })
        val isoTime = item.start_time?.takeIf { it.isNotBlank() } ?: SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date())

        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"RunTrack App\"\n")
        sb.append("  xmlns=\"http://www.topografix.com/GPX/1/1\"\n")
        sb.append("  xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"\n")
        sb.append("  xsi:schemaLocation=\"http://www.topografix.com/GPX/1/1 http://www.topografix.com/GPX/1/1/gpx.xsd\">\n")
        sb.append("  <metadata>\n")
        sb.append("    <name>").append(titleEscaped).append("</name>\n")
        sb.append("    <time>").append(isoTime).append("</time>\n")
        sb.append("  </metadata>\n")
        sb.append("  <trk>\n")
        sb.append("    <name>").append(titleEscaped).append("</name>\n")
        sb.append("    <type>Running</type>\n")
        sb.append("    <trkseg>\n")

        for (pt in points) {
            sb.append("      <trkpt lat=\"").append(pt.lat).append("\" lon=\"").append(pt.lng).append("\">\n")
            sb.append("        <ele>0.0</ele>\n")
            sb.append("        <time>").append(isoTime).append("</time>\n")
            sb.append("      </trkpt>\n")
        }

        sb.append("    </trkseg>\n")
        sb.append("  </trk>\n")
        sb.append("</gpx>\n")

        return sb.toString()
    }

    private fun escapeXml(str: String): String {
        return str.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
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
}
