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
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.runtrack.network.model.community.GpsArtRouteDto
import com.example.runtrack.network.model.dashboard.RoutePointDto
import com.example.runtrack.util.DeviceLocationHelper
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.OnMapReadyCallback
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.LatLng
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.gson.Gson
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class GpsArtActivity : AppCompatActivity(), OnMapReadyCallback {

    companion object {
        const val EXTRA_SELECTED_ROUTE_ID = "EXTRA_SELECTED_ROUTE_ID"
        const val EXTRA_LAT = "EXTRA_LAT"
        const val EXTRA_LON = "EXTRA_LON"
    }

    private lateinit var rvSuggestions: RecyclerView
    private var drawOverlay: GpsArtDrawingView? = null
    private var switchSnapRoad: SwitchCompat? = null
    private var googleMap: GoogleMap? = null
    private var routes: List<GpsArtRouteDto> = emptyList()
    private var selectedRoute: GpsArtRouteDto? = null
    private var customRoute: GpsArtRouteDto? = null
    private var currentLat: Double? = null
    private var currentLon: Double? = null
    private var areaLabel: String = "Đang định vị GPS..."
    private var requestedRouteId: String? = null
    private var isDrawMode: Boolean = false
    private var cancelLocationRequest: (() -> Unit)? = null
    private var matchJob: Job? = null
    private val drawingState = GpsArtDrawingState()
    private val gson = Gson()

    private val locationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            proceedAfterLocationPermission()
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
        matchJob?.cancel()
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
        drawOverlay = findViewById(R.id.touch_draw_overlay)
        switchSnapRoad = findViewById(R.id.switch_snap_road)

        findViewById<TextView>(R.id.tv_btn_home)?.setOnClickListener { finish() }
        findViewById<ImageView>(R.id.btn_close_gps_art)?.setOnClickListener { finish() }
        findViewById<MaterialButton>(R.id.btn_start_run_art)?.setOnClickListener {
            startActivity(GpsArtMapHelper.buildTrackingIntent(this, activeRoute(), gson))
        }
        findViewById<View>(R.id.btn_save_route)?.setOnClickListener { saveCurrentRoute() }
        findViewById<View>(R.id.btn_share_friends)?.setOnClickListener {
            val target = activeRoute()
            if (target == null) Toast.makeText(this, "Chưa có tuyến đường để chia sẻ", Toast.LENGTH_SHORT).show()
            else GpsArtRouteEditorHelper.shareRoute(this, target, areaLabel)
        }
        setupMapControlButtons()
        setupDrawingControls()
        setDrawMode(false)
    }

    private fun setupMapControlButtons() {
        findViewById<View>(R.id.btn_gps_art_zoom_in)?.setOnClickListener { googleMap?.animateCamera(CameraUpdateFactory.zoomIn()) }
        findViewById<View>(R.id.btn_gps_art_zoom_out)?.setOnClickListener { googleMap?.animateCamera(CameraUpdateFactory.zoomOut()) }
        findViewById<View>(R.id.btn_gps_art_location)?.setOnClickListener {
            val la = currentLat; val lo = currentLon
            if (la != null && lo != null) googleMap?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(la, lo), 15.8f))
            else startLocationFlow()
        }
    }

    private fun setupDrawingControls() {
        findViewById<View>(R.id.tab_draw_manual)?.setOnClickListener { setDrawMode(true) }
        findViewById<View>(R.id.tab_load_ai_sample)?.setOnClickListener { setDrawMode(false) }
        findViewById<View>(R.id.btn_draw_pencil)?.setOnClickListener { setDrawMode(true) }
        findViewById<View>(R.id.btn_draw_eraser)?.setOnClickListener { eraseDrawing() }
        findViewById<View>(R.id.btn_draw_undo)?.setOnClickListener { if (drawingState.undo()) applyDrawingPoints(drawingState.currentPoints()) }
        findViewById<View>(R.id.btn_draw_redo)?.setOnClickListener { if (drawingState.redo()) applyDrawingPoints(drawingState.currentPoints()) }
        switchSnapRoad?.setOnCheckedChangeListener { _, _ ->
            if (isDrawMode && drawingState.currentPoints().size >= 2) applyDrawingPoints(drawingState.currentPoints()) else refreshToolbar()
        }
        drawOverlay?.onStrokeFinished = { screenPoints ->
            googleMap?.let { map ->
                val geoPoints = GpsArtRouteEditorHelper.projectPointsToGeo(map, screenPoints)
                if (geoPoints.size >= 2) { drawingState.pushStroke(geoPoints); applyDrawingPoints(geoPoints) }
            }
        }
    }

    private fun setDrawMode(enabled: Boolean) {
        isDrawMode = enabled
        drawOverlay?.visibility = if (enabled) View.VISIBLE else View.GONE
        drawOverlay?.isDrawingEnabled = enabled
        rootView()?.let { GpsArtRouteEditorHelper.updateModeTabs(it, enabled) }
        refreshToolbar()
        if (enabled) {
            val pts = drawingState.currentPoints()
            if (pts.size >= 2) applyDrawingPoints(pts)
            else rootView()?.let { GpsArtRouteEditorHelper.resetEmptyDrawingMetrics(it, areaLabel, isSnapEnabled()) }
        } else {
            selectedRoute?.let { selectRoute(it) }
        }
    }

    private fun eraseDrawing() {
        if (!drawingState.clear()) return
        matchJob?.cancel()
        customRoute = null
        googleMap?.clear()
        refreshToolbar()
        rootView()?.let { GpsArtRouteEditorHelper.resetEmptyDrawingMetrics(it, areaLabel, isSnapEnabled()) }
        findViewById<TextView>(R.id.tv_map_route_badge)?.text = "ĐÃ XÓA NÉT VẼ"
    }

    private fun applyDrawingPoints(rawPoints: List<RoutePointDto>) {
        matchJob?.cancel()
        refreshToolbar()
        if (rawPoints.size < 2) {
            customRoute = null
            googleMap?.clear()
            rootView()?.let { GpsArtRouteEditorHelper.resetEmptyDrawingMetrics(it, areaLabel, isSnapEnabled()) }
            return
        }
        googleMap?.let { GpsArtMapHelper.drawCustomPath(it, rawPoints, false, "Tuyến Vẽ Tay") }
        if (isSnapEnabled()) {
            rootView()?.let { GpsArtRouteEditorHelper.bindEngineStatus(it, "Đang bám đường phố thật qua OSRM...", 45) }
            findViewById<TextView>(R.id.tv_map_route_badge)?.text = "ĐANG KHỚP ĐƯỜNG..."
        }
        matchJob = lifecycleScope.launch {
            val result = GpsArtRouteEditorHelper.resolveDrawnRoute(rawPoints, areaLabel, isSnapEnabled())
            if (isFinishing || isDestroyed) return@launch
            bindCustomRouteResult(result)
        }
    }

    private fun bindCustomRouteResult(result: DrawnRouteResolution) {
        customRoute = result.route
        googleMap?.let { GpsArtMapHelper.drawCustomPath(it, result.route.points, result.isSnapped, result.route.name) }
        rootView()?.let { root ->
            GpsArtMapHelper.bindRouteMetrics(root, result.route, areaLabel, result.isSnapped)
            GpsArtRouteEditorHelper.bindTerrainSummary(root, result.route, result.isSnapped)
            GpsArtRouteEditorHelper.bindEngineStatus(root, result.statusDesc, result.progressPercent)
        }
    }

    private fun attachGoogleMap() {
        val existing = supportFragmentManager.findFragmentById(R.id.gps_art_map_container) as? SupportMapFragment
        val mapFragment = existing ?: SupportMapFragment.newInstance().also {
            supportFragmentManager.beginTransaction().replace(R.id.gps_art_map_container, it).commit()
        }
        mapFragment.getMapAsync(this)
    }

    override fun onMapReady(map: GoogleMap) {
        googleMap = map
        map.uiSettings.isZoomControlsEnabled = false
        if (DeviceLocationHelper.hasLocationPermission(this)) {
            GpsArtMapHelper.enableMyLocationAndFocus(this, map, currentLat, currentLon)
        }
        if (isDrawMode && drawingState.currentPoints().size >= 2) {
            customRoute?.let { GpsArtMapHelper.drawCustomPath(map, it.points, isSnapEnabled(), it.name) }
        } else {
            selectedRoute?.let { GpsArtMapHelper.drawRouteOnMap(map, it) }
        }
    }

    private fun startLocationFlow() {
        if (!DeviceLocationHelper.hasLocationPermission(this)) {
            locationPermLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            return
        }
        proceedAfterLocationPermission()
    }

    private fun proceedAfterLocationPermission() {
        val lat = currentLat
        val lon = currentLon
        if (lat != null && lon != null) {
            googleMap?.let { GpsArtMapHelper.enableMyLocationAndFocus(this, it, lat, lon) }
            loadRealRoutesForLocation(lat, lon)
        } else {
            locateAndLoadRoutes()
        }
    }

    private fun locateAndLoadRoutes() {
        cancelLocationRequest?.invoke()
        cancelLocationRequest = DeviceLocationHelper.requestCurrentLocation(this) { location ->
            if (isFinishing || isDestroyed) return@requestCurrentLocation
            if (location == null) {
                findViewById<TextView>(R.id.tv_map_route_badge)?.text = "KHÔNG LẤY ĐƯỢC GPS"
                Toast.makeText(this, "Hãy bật GPS trên điện thoại để tải bản đồ và tuyến thật", Toast.LENGTH_LONG).show()
                bindRoutes(SavedGpsRouteStore.getSavedRoutes(this))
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
            val (resolvedArea, merged) = GpsArtMapHelper.fetchAreaAndRoutes(this@GpsArtActivity, lat, lon)
            if (isFinishing || isDestroyed) return@launch
            areaLabel = resolvedArea
            findViewById<TextView>(R.id.tv_map_location_badge)?.text = resolvedArea
            if (merged.isEmpty()) {
                findViewById<TextView>(R.id.tv_map_route_badge)?.text = "CHƯA TẢI ĐƯỢC TUYẾN"
                Toast.makeText(this@GpsArtActivity, "Chưa tải được tuyến đường thật quanh vị trí của bạn", Toast.LENGTH_LONG).show()
            } else {
                bindRoutes(merged)
            }
        }
    }

    private fun bindRoutes(loadedRoutes: List<GpsArtRouteDto>) {
        routes = loadedRoutes
        rootView()?.let { GpsArtRouteEditorHelper.bindSuggestionsCount(it, routes.size) }
        val suggestions = loadedRoutes.map { GpsArtMapHelper.toSuggestion(it) }
        rvSuggestions.adapter = ArtSuggestionsAdapter(suggestions) { item ->
            val route = routes.firstOrNull { it.id == item.id } ?: return@ArtSuggestionsAdapter
            if (isDrawMode) setDrawMode(false)
            selectRoute(route)
            Toast.makeText(this, "Đã chọn: ${route.name}", Toast.LENGTH_SHORT).show()
        }
        if (!isDrawMode) {
            val initial = loadedRoutes.firstOrNull { it.id == requestedRouteId } ?: loadedRoutes.firstOrNull()
            initial?.let { selectRoute(it) }
        }
    }

    private fun selectRoute(route: GpsArtRouteDto) {
        selectedRoute = route
        rootView()?.let { root ->
            GpsArtMapHelper.bindRouteMetrics(root, route, areaLabel, true)
            GpsArtRouteEditorHelper.bindTerrainSummary(root, route, true)
            GpsArtRouteEditorHelper.bindEngineStatus(root, "Tuyến GPS thật quanh $areaLabel (${route.points.size} tọa độ).", 100)
        }
        googleMap?.let { GpsArtMapHelper.drawRouteOnMap(it, route) }
    }

    private fun saveCurrentRoute() {
        val target = activeRoute() ?: return Toast.makeText(this, "Chưa có tuyến đường hợp lệ để lưu", Toast.LENGTH_SHORT).show()
        if (target.points.size < 2) return Toast.makeText(this, "Chưa có tuyến đường hợp lệ để lưu", Toast.LENGTH_SHORT).show()
        val saved = SavedGpsRouteStore.saveRoute(this, target)
        selectedRoute = target
        bindRoutes(GpsArtRouteEditorHelper.mergeSavedAndLoaded(saved, routes))
        Toast.makeText(this, "Đã lưu tuyến: ${target.name}", Toast.LENGTH_SHORT).show()
    }

    private fun activeRoute(): GpsArtRouteDto? = if (isDrawMode) customRoute ?: selectedRoute else selectedRoute ?: customRoute
    private fun isSnapEnabled(): Boolean = switchSnapRoad?.isChecked ?: true
    private fun rootView(): View? = findViewById(R.id.root_layout_gps_art)
    private fun refreshToolbar() {
        rootView()?.let { GpsArtRouteEditorHelper.updateDrawingToolbar(it, isDrawMode, drawingState.canUndo(), drawingState.canRedo(), drawingState.currentPoints().isNotEmpty()) }
    }

    private fun setupBottomNavigation() {
        val bottomNav = findViewById<BottomNavigationView>(R.id.bottom_navigation) ?: return
        bottomNav.selectedItemId = R.id.nav_tracking
        bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_activity -> { startActivity(Intent(this, DashboardActivity::class.java)); finish(); true }
                R.id.nav_tracking -> { com.example.runtrack.util.ActiveRunManager.handleTrackingTabClick(this) { bottomNav.selectedItemId = R.id.nav_activity }; true }
                R.id.nav_leaderboard -> { startActivity(Intent(this, LeaderboardActivity::class.java)); true }
                R.id.nav_profile -> { startActivity(Intent(this, ProfileActivity::class.java)); true }
                else -> false
            }
        }
    }
}
