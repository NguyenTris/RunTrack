package com.example.runtrack

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.model.dashboard.ActivityCreateRequest
import com.example.runtrack.network.model.dashboard.RoutePointDto
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.OnMapReadyCallback
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.Polyline
import com.google.android.gms.maps.model.PolylineOptions
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

class TrackingActivity : AppCompatActivity(), OnMapReadyCallback {

    companion object {
        const val EXTRA_ROUTE_NAME = "EXTRA_ROUTE_NAME"
        const val EXTRA_ROUTE_POINTS_JSON = "EXTRA_ROUTE_POINTS_JSON"
    }

    private var isPaused = false
    private var isStopping = false
    private var elapsedSeconds = 0
    private var timerJob: Job? = null

    private var tvDistanceValue: TextView? = null
    private var tvDurationValue: TextView? = null
    private var tvPaceValue: TextView? = null

    private var googleMap: GoogleMap? = null
    private var livePolyline: Polyline? = null
    private var routeName: String? = null
    private var guidePoints: List<RoutePointDto> = emptyList()

    // Real GPS Tracking variables
    private var locationManager: LocationManager? = null
    private var locationListener: LocationListener? = null
    private var lastRealLocation: Location? = null
    private var totalRealDistanceMeters = 0.0
    private val recordedPoints: MutableList<RoutePointDto> = mutableListOf()

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val fineGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarseGranted = permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (fineGranted || coarseGranted) {
            enableMyLocationOnMap()
            startLocationUpdates()
        } else {
            Toast.makeText(
                this,
                "Cần cấp quyền truy cập vị trí để theo dõi quãng đường thực tế",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_tracking)

        locationManager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager

        applyWindowInsets()
        parseRouteExtras()
        initViews()
        attachGoogleMap()
        updateLiveMetricsUi()
        startRunTimer()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopLocationUpdates()
        timerJob?.cancel()
    }

    private fun applyWindowInsets() {
        val root = findViewById<View>(R.id.root_layout_tracking) ?: return
        val topBar = findViewById<View>(R.id.layout_top_bar_tracking)
        val extraTopPx = (12 * resources.displayMetrics.density).roundToInt()
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            root.setPadding(bars.left, 0, bars.right, bars.bottom)
            topBar?.setPadding(
                topBar.paddingLeft,
                bars.top + extraTopPx,
                topBar.paddingRight,
                topBar.paddingBottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun parseRouteExtras() {
        routeName = intent.getStringExtra(EXTRA_ROUTE_NAME)
        val pointsJson = intent.getStringExtra(EXTRA_ROUTE_POINTS_JSON) ?: return
        try {
            val type = object : TypeToken<List<RoutePointDto>>() {}.type
            guidePoints = Gson().fromJson<List<RoutePointDto>>(pointsJson, type).orEmpty()
        } catch (_: Exception) {
            guidePoints = emptyList()
        }
    }

    private fun initViews() {
        tvDistanceValue = findViewById(R.id.tv_distance_value)
        tvDurationValue = findViewById(R.id.tv_duration_value)
        tvPaceValue = findViewById(R.id.tv_pace_value)

        findViewById<ImageView>(R.id.btn_back_tracking)?.setOnClickListener { finish() }
        findViewById<MaterialButton>(R.id.btn_pause_run)?.let { btn ->
            btn.setOnClickListener { togglePause(btn) }
        }
        findViewById<MaterialCardView>(R.id.btn_hold_stop)?.let { btn ->
            btn.setOnClickListener { stopAndSaveRun(btn) }
        }
        findViewById<View>(R.id.btn_gps_art)?.setOnClickListener {
            startActivity(Intent(this, GpsArtActivity::class.java))
        }
        setupMapControls()
    }

    private fun setupMapControls() {
        findViewById<View>(R.id.btn_map_zoom_in)?.setOnClickListener {
            googleMap?.animateCamera(CameraUpdateFactory.zoomIn())
        }
        findViewById<View>(R.id.btn_map_zoom_out)?.setOnClickListener {
            googleMap?.animateCamera(CameraUpdateFactory.zoomOut())
        }
        findViewById<View>(R.id.btn_map_location)?.setOnClickListener {
            moveToCurrentRealLocation()
        }
    }

    private fun attachGoogleMap() {
        val existing = supportFragmentManager.findFragmentById(R.id.map_container) as? SupportMapFragment
        val mapFragment = existing ?: SupportMapFragment.newInstance().also {
            supportFragmentManager.beginTransaction()
                .replace(R.id.map_container, it)
                .commit()
        }
        mapFragment.getMapAsync(this)
    }

    override fun onMapReady(map: GoogleMap) {
        googleMap = map
        map.uiSettings.isZoomControlsEnabled = false

        if (guidePoints.isNotEmpty()) {
            val guideLatLngs = guidePoints.map { LatLng(it.lat, it.lng) }
            map.addPolyline(
                PolylineOptions()
                    .addAll(guideLatLngs)
                    .color(Color.parseColor("#66FFFFFF"))
                    .width(8f)
                    .geodesic(true)
            )
            GpsArtMapHelper.zoomToPoints(map, guideLatLngs, 96)
        }

        livePolyline = map.addPolyline(
            PolylineOptions()
                .color(GpsArtMapHelper.NEON_GREEN)
                .width(12f)
                .geodesic(true)
        )
        syncLivePolyline()

        if (hasLocationPermission()) {
            enableMyLocationOnMap()
            startLocationUpdates()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    private fun enableMyLocationOnMap() {
        if (!hasLocationPermission()) return
        try {
            googleMap?.isMyLocationEnabled = true
        } catch (e: SecurityException) {
            Log.e("TrackingActivity", "Lỗi bật MyLocation layer: ${e.message}")
        }
    }

    private fun startLocationUpdates() {
        if (!hasLocationPermission()) return
        val lm = locationManager ?: return

        try {
            // Lấy vị trí gần nhất từ GPS provider hoặc Network provider
            val lastGps = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            val lastNet = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            val initialLoc = lastGps ?: lastNet
            if (initialLoc != null && lastRealLocation == null) {
                onRealLocationReceived(initialLoc, isInitialFix = true)
            }

            locationListener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    onRealLocationReceived(location, isInitialFix = false)
                }

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }

            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    1000L,
                    1f,
                    locationListener!!
                )
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    2000L,
                    2f,
                    locationListener!!
                )
            }
        } catch (e: SecurityException) {
            Log.e("TrackingActivity", "Lỗi mở luồng cập nhật GPS: ${e.message}", e)
        }
    }

    private fun stopLocationUpdates() {
        locationListener?.let {
            try {
                locationManager?.removeUpdates(it)
            } catch (e: SecurityException) {
                Log.e("TrackingActivity", "Lỗi hủy cập nhật GPS: ${e.message}")
            }
            locationListener = null
        }
    }

    private fun onRealLocationReceived(location: Location, isInitialFix: Boolean = false) {
        val newLatLng = LatLng(location.latitude, location.longitude)

        if (isInitialFix || (recordedPoints.isEmpty() && guidePoints.isEmpty())) {
            googleMap?.animateCamera(CameraUpdateFactory.newLatLngZoom(newLatLng, 16.5f))
        }

        if (!isPaused && !isStopping) {
            val previousLoc = lastRealLocation
            if (previousLoc != null) {
                val distDeltaMeters = previousLoc.distanceTo(location)
                if (distDeltaMeters >= 1.0) {
                    totalRealDistanceMeters += distDeltaMeters.toDouble()
                    recordedPoints.add(RoutePointDto(location.latitude, location.longitude))
                    lastRealLocation = location
                    syncLivePolyline()
                    googleMap?.animateCamera(CameraUpdateFactory.newLatLng(newLatLng))
                }
            } else {
                lastRealLocation = location
                recordedPoints.add(RoutePointDto(location.latitude, location.longitude))
                syncLivePolyline()
                googleMap?.animateCamera(CameraUpdateFactory.newLatLngZoom(newLatLng, 16.5f))
            }
            updateLiveMetricsUi()
        }
    }

    private fun moveToCurrentRealLocation() {
        if (!hasLocationPermission()) {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
            return
        }

        val lm = locationManager
        val currentLoc = try {
            lastRealLocation 
                ?: lm?.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: lm?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        } catch (e: SecurityException) {
            lastRealLocation
        }

        if (currentLoc != null) {
            lastRealLocation = currentLoc
            val latLng = LatLng(currentLoc.latitude, currentLoc.longitude)
            googleMap?.animateCamera(CameraUpdateFactory.newLatLngZoom(latLng, 16.5f))
        } else {
            Toast.makeText(this, "Đang định vị tín hiệu GPS...", Toast.LENGTH_SHORT).show()
        }
    }

    private fun togglePause(btnPause: MaterialButton) {
        isPaused = !isPaused
        if (isPaused) {
            btnPause.text = "TIẾP TỤC"
            Toast.makeText(this, "Tạm dừng buổi chạy", Toast.LENGTH_SHORT).show()
        } else {
            btnPause.text = "TẠM DỪNG"
            Toast.makeText(this, "Tiếp tục chạy...", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startRunTimer() {
        timerJob?.cancel()
        timerJob = lifecycleScope.launch {
            while (isActive) {
                delay(1000L)
                if (!isPaused && !isStopping) {
                    elapsedSeconds += 1
                    updateLiveMetricsUi()
                }
            }
        }
    }

    private fun syncLivePolyline() {
        livePolyline?.points = recordedPoints.map { LatLng(it.lat, it.lng) }
    }

    private fun updateLiveMetricsUi() {
        val minutes = elapsedSeconds / 60
        val seconds = elapsedSeconds % 60
        val distanceKm = totalRealDistanceMeters / 1000.0

        tvDurationValue?.text = String.format(Locale.US, "%02d:%02d", minutes, seconds)
        tvDistanceValue?.text = String.format(Locale.US, "%.2f", distanceKm)

        if (distanceKm > 0.01 && elapsedSeconds > 0) {
            val paceSecPerKm = (elapsedSeconds / distanceKm).roundToInt()
            val pMin = paceSecPerKm / 60
            val pSec = paceSecPerKm % 60
            tvPaceValue?.text = String.format(Locale.US, "%d'%02d\"", pMin, pSec)
        } else {
            tvPaceValue?.text = "--'--\""
        }
    }

    private fun stopAndSaveRun(btnStop: MaterialCardView) {
        if (isStopping) return
        isStopping = true
        isPaused = true
        timerJob?.cancel()
        stopLocationUpdates()
        btnStop.isEnabled = false

        val durationSeconds = maxOf(1, elapsedSeconds)
        val distanceKm = (totalRealDistanceMeters / 1000.0 * 100.0).roundToInt() / 100.0
        val avgPaceSeconds = if (distanceKm > 0.01) {
            (durationSeconds / distanceKm).roundToInt()
        } else {
            0
        }
        val caloriesBurned = maxOf(1, (distanceKm * 65.0).roundToInt())
        val runTitle = routeName?.takeIf { it.isNotBlank() }?.let { "GPS Art: $it" } ?: "Buổi chạy RunTrack"

        val pointsPayload = recordedPoints.ifEmpty {
            lastRealLocation?.let { listOf(RoutePointDto(it.latitude, it.longitude)) } ?: emptyList()
        }

        val request = ActivityCreateRequest(
            title = runTitle,
            distance_km = distanceKm,
            duration_seconds = durationSeconds,
            avg_pace_seconds = avgPaceSeconds,
            calories_burned = caloriesBurned,
            route_points = pointsPayload
        )

        lifecycleScope.launch {
            val createdItem = saveActivityToServer(request)
            val saved = createdItem != null
            val toastMsg = if (saved) "Đã lưu buổi chạy lên máy chủ!" else "Ngoại tuyến: đã lưu buổi chạy cục bộ."
            Toast.makeText(this@TrackingActivity, toastMsg, Toast.LENGTH_SHORT).show()

            val finalItem = createdItem ?: com.example.runtrack.network.model.dashboard.ActivityItem(
                id = "local_${System.currentTimeMillis()}",
                title = runTitle,
                activity_type = "Ngoài trời",
                distance_km = distanceKm.toFloat(),
                duration_seconds = durationSeconds,
                avg_pace_seconds = avgPaceSeconds,
                calories_burned = caloriesBurned,
                avg_heart_rate = 145,
                route_points = pointsPayload
            )
            openRunSummary(finalItem, saved)
        }
    }

    private suspend fun saveActivityToServer(request: ActivityCreateRequest): com.example.runtrack.network.model.dashboard.ActivityItem? {
        return try {
            val response = withContext(Dispatchers.IO) {
                ApiClient.getAuthenticatedService(this@TrackingActivity).createActivity(request)
            }
            if (response.isSuccessful) response.body() else null
        } catch (_: Exception) {
            null
        }
    }

    private fun openRunSummary(item: com.example.runtrack.network.model.dashboard.ActivityItem, saved: Boolean) {
        val intent = Intent(this, RunSummaryActivity::class.java).apply {
            putExtra(RunSummaryActivity.EXTRA_ACTIVITY_JSON, Gson().toJson(item))
            putExtra(RunSummaryActivity.EXTRA_DISTANCE_KM, item.distance_km.toDouble())
            putExtra(RunSummaryActivity.EXTRA_DURATION_SECONDS, item.duration_seconds)
            putExtra(RunSummaryActivity.EXTRA_ACTIVITY_SAVED, saved)
        }
        startActivity(intent)
        finish()
    }
}
