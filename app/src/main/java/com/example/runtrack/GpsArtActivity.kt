package com.example.runtrack

import android.Manifest
import android.content.Intent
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
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.model.community.GpsArtRouteDto
import com.example.runtrack.util.DeviceLocationHelper
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.OnMapReadyCallback
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.LatLng
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class GpsArtActivity : AppCompatActivity(), OnMapReadyCallback {

    companion object {
        const val EXTRA_SELECTED_ROUTE_ID = "EXTRA_SELECTED_ROUTE_ID"
        const val EXTRA_LAT = "EXTRA_LAT"
        const val EXTRA_LON = "EXTRA_LON"
    }

    private lateinit var rvSuggestions: RecyclerView
    private var googleMap: GoogleMap? = null
    private var routes: List<GpsArtRouteDto> = emptyList()
    private var selectedRoute: GpsArtRouteDto? = null
    private var currentLat: Double? = null
    private var currentLon: Double? = null
    private var areaLabel: String = "Đang định vị GPS..."
    private var requestedRouteId: String? = null
    private var cancelLocationRequest: (() -> Unit)? = null
    private val gson = Gson()

    private val locationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            locateAndLoadRoutes()
        } else {
            findViewById<TextView>(R.id.tv_map_route_badge)?.text = "CHƯA CÓ QUYỀN GPS"
            Toast.makeText(this, "Vui lòng cấp quyền vị trí để gợi ý tuyến chạy thật", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.fragment_gps_art)

        findViewById<View>(R.id.root_layout_gps_art)?.let { root ->
            ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                root.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }

        parseIncomingExtras()
        initViews()
        attachGoogleMap()
        setupBottomNavigation()
        startLocationFlow()
    }

    override fun onDestroy() {
        cancelLocationRequest?.invoke()
        super.onDestroy()
    }

    private fun parseIncomingExtras() {
        requestedRouteId = intent.getStringExtra(EXTRA_SELECTED_ROUTE_ID)
        if (intent.hasExtra(EXTRA_LAT) && intent.hasExtra(EXTRA_LON)) {
            currentLat = intent.getDoubleExtra(EXTRA_LAT, 0.0)
            currentLon = intent.getDoubleExtra(EXTRA_LON, 0.0)
        }
    }

    private fun initViews() {
        rvSuggestions = findViewById(R.id.rv_art_suggestions)
        rvSuggestions.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)

        findViewById<TextView>(R.id.tv_btn_home)?.setOnClickListener { finish() }
        findViewById<ImageView>(R.id.btn_close_gps_art)?.setOnClickListener { finish() }
        findViewById<MaterialButton>(R.id.btn_start_run_art)?.setOnClickListener {
            startTrackingWithSelectedRoute()
        }
        findViewById<View>(R.id.btn_gps_art_zoom_in)?.setOnClickListener {
            googleMap?.animateCamera(CameraUpdateFactory.zoomIn())
        }
        findViewById<View>(R.id.btn_gps_art_zoom_out)?.setOnClickListener {
            googleMap?.animateCamera(CameraUpdateFactory.zoomOut())
        }
        findViewById<View>(R.id.btn_gps_art_location)?.setOnClickListener {
            val la = currentLat
            val lo = currentLon
            if (la != null && lo != null) {
                googleMap?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(la, lo), 15.8f))
            } else {
                startLocationFlow()
            }
        }
    }

    private fun attachGoogleMap() {
        val existing = supportFragmentManager.findFragmentById(R.id.gps_art_map_container) as? SupportMapFragment
        val mapFragment = existing ?: SupportMapFragment.newInstance().also {
            supportFragmentManager.beginTransaction()
                .replace(R.id.gps_art_map_container, it)
                .commit()
        }
        mapFragment.getMapAsync(this)
    }

    override fun onMapReady(map: GoogleMap) {
        googleMap = map
        map.uiSettings.isZoomControlsEnabled = false
        GpsArtMapHelper.enableMyLocationAndFocus(this, map, currentLat, currentLon)
        selectedRoute?.let { GpsArtMapHelper.drawRouteOnMap(map, it) }
    }

    private fun startLocationFlow() {
        val lat = currentLat
        val lon = currentLon
        if (lat != null && lon != null) {
            loadRealRoutesForLocation(lat, lon)
            return
        }
        if (DeviceLocationHelper.hasLocationPermission(this)) {
            locateAndLoadRoutes()
        } else {
            locationPermLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            )
        }
    }

    private fun locateAndLoadRoutes() {
        cancelLocationRequest?.invoke()
        cancelLocationRequest = DeviceLocationHelper.requestCurrentLocation(this) { location ->
            if (isFinishing || isDestroyed) return@requestCurrentLocation
            if (location == null) {
                findViewById<TextView>(R.id.tv_map_route_badge)?.text = "KHÔNG LẤY ĐƯỢC GPS"
                Toast.makeText(this, "Hãy bật GPS trên điện thoại để tải bản đồ và tuyến thật", Toast.LENGTH_LONG).show()
                return@requestCurrentLocation
            }
            currentLat = location.latitude
            currentLon = location.longitude
            googleMap?.let { GpsArtMapHelper.enableMyLocationAndFocus(this, it, location.latitude, location.longitude) }
            loadRealRoutesForLocation(location.latitude, location.longitude)
        }
    }

    private fun loadRealRoutesForLocation(lat: Double, lon: Double) {
        findViewById<TextView>(R.id.tv_map_route_badge)?.text = "ĐANG TÍNH TUYẾN ĐƯỜNG THẬT..."
        lifecycleScope.launch {
            val resolvedArea = withContext(Dispatchers.IO) {
                DeviceLocationHelper.resolveAreaLabel(this@GpsArtActivity, lat, lon)
            }
            areaLabel = resolvedArea
            findViewById<TextView>(R.id.tv_map_location_badge)?.text = resolvedArea

            val loaded = try {
                val res = withContext(Dispatchers.IO) {
                    ApiClient.instance.getGpsArtRoutes(lat = lat, lon = lon, city = resolvedArea)
                }
                if (res.isSuccessful && !res.body().isNullOrEmpty()) res.body()!! else emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            if (isFinishing || isDestroyed) return@launch
            if (loaded.isEmpty()) {
                findViewById<TextView>(R.id.tv_map_route_badge)?.text = "CHƯA TẢI ĐƯỢC TUYẾN"
                Toast.makeText(
                    this@GpsArtActivity,
                    "Chưa tải được tuyến đường thật quanh vị trí của bạn",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                bindRoutes(loaded)
            }
        }
    }

    private fun bindRoutes(loadedRoutes: List<GpsArtRouteDto>) {
        routes = loadedRoutes
        val suggestions = loadedRoutes.map { GpsArtMapHelper.toSuggestion(it) }
        rvSuggestions.adapter = ArtSuggestionsAdapter(suggestions) { item ->
            val route = routes.firstOrNull { it.id == item.id } ?: return@ArtSuggestionsAdapter
            selectRoute(route)
            Toast.makeText(this, "Đã chọn: ${route.name}", Toast.LENGTH_SHORT).show()
        }
        val initial = loadedRoutes.firstOrNull { it.id == requestedRouteId } ?: loadedRoutes.firstOrNull()
        initial?.let { selectRoute(it) }
    }

    private fun selectRoute(route: GpsArtRouteDto) {
        selectedRoute = route
        findViewById<View>(R.id.root_layout_gps_art)?.let { root ->
            GpsArtMapHelper.bindRouteMetrics(root, route, areaLabel)
        }
        googleMap?.let { GpsArtMapHelper.drawRouteOnMap(it, route) }
    }

    private fun startTrackingWithSelectedRoute() {
        val intent = Intent(this, TrackingActivity::class.java)
        selectedRoute?.let { route ->
            intent.putExtra(TrackingActivity.EXTRA_ROUTE_NAME, route.name)
            intent.putExtra(TrackingActivity.EXTRA_ROUTE_POINTS_JSON, gson.toJson(route.points))
        }
        startActivity(intent)
    }

    private fun setupBottomNavigation() {
        val bottomNav = findViewById<BottomNavigationView>(R.id.bottom_navigation)
        bottomNav?.selectedItemId = R.id.nav_tracking
        bottomNav?.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_activity -> {
                    startActivity(Intent(this, DashboardActivity::class.java))
                    finish()
                    true
                }
                R.id.nav_tracking -> {
                    com.example.runtrack.util.ActiveRunManager.handleTrackingTabClick(this) {
                        bottomNav.selectedItemId = R.id.nav_activity
                    }
                    true
                }
                R.id.nav_leaderboard -> {
                    startActivity(Intent(this, LeaderboardActivity::class.java))
                    true
                }
                R.id.nav_profile -> {
                    startActivity(Intent(this, ProfileActivity::class.java))
                    true
                }
                else -> false
            }
        }
    }
}
