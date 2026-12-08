package com.example.runtrack

import android.Manifest
import android.os.Bundle
import android.view.View
import android.widget.EditText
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
import com.google.android.material.button.MaterialButton
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class GpsArtActivity : AppCompatActivity(), OnMapReadyCallback {

    companion object {
        const val EXTRA_SELECTED_ROUTE_ID = "EXTRA_SELECTED_ROUTE_ID"
        const val EXTRA_LAT = "EXTRA_LAT"
        const val EXTRA_LON = "EXTRA_LON"
        const val EXTRA_PRELOADED_ROUTE_JSON = "EXTRA_PRELOADED_ROUTE_JSON"
    }

    private lateinit var rvSuggestions: RecyclerView
    private var drawOverlay: GpsArtDrawingView? = null
    private var mapContainer: MapTouchInterceptLayout? = null
    private var switchSnapRoad: SwitchCompat? = null
    private var switchMapGestures: SwitchCompat? = null
    private var etTargetDistance: EditText? = null
    private var googleMap: GoogleMap? = null
    private var routes: List<GpsArtRouteDto> = emptyList()
    private var selectedRoute: GpsArtRouteDto? = null
    private var preloadedRoute: GpsArtRouteDto? = null
    private var customRoute: GpsArtRouteDto? = null
    private var currentLat: Double? = null
    private var currentLon: Double? = null
    private var areaLabel: String = "Đang định vị GPS..."
    private var requestedRouteId: String? = null
    private var isDrawMode: Boolean = false
    private var isCanvasDrawing: Boolean = false
    private var isPickingStartPoint: Boolean = false
    private var customStartLat: Double? = null
    private var customStartLon: Double? = null
    private var targetDistanceKm: Double? = null
    private var cancelLocationRequest: (() -> Unit)? = null
    private var matchJob: Job? = null
    private var suggestJob: Job? = null
    private val drawingState = GpsArtDrawingState()
    private val gson = Gson()

    private val locationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) proceedAfterLocationPermission()
        else {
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
        GpsArtMapHelper.setupBottomNavigation(this, findViewById(R.id.bottom_navigation), true)
        preloadedRoute?.let(::bindPreloadedRoute) ?: startLocationFlow()
    }

    override fun onDestroy() { cancelLocationRequest?.invoke(); matchJob?.cancel(); suggestJob?.cancel(); super.onDestroy() }
    private fun parseIncomingExtras() {
        requestedRouteId = intent.getStringExtra(EXTRA_SELECTED_ROUTE_ID)
        preloadedRoute = intent.getStringExtra(EXTRA_PRELOADED_ROUTE_JSON)
            ?.let { runCatching { gson.fromJson(it, GpsArtRouteDto::class.java) }.getOrNull() }
            ?.takeIf { it.points.size >= 2 }
        val preloaded = preloadedRoute
        if (preloaded != null) {
            selectedRoute = preloaded; areaLabel = preloaded.city.ifBlank { "Lộ trình đề xuất" }
            customStartLat = preloaded.points.first().lat; customStartLon = preloaded.points.first().lng
        } else if (intent.hasExtra(EXTRA_LAT) && intent.hasExtra(EXTRA_LON)) {
            currentLat = intent.getDoubleExtra(EXTRA_LAT, 0.0); currentLon = intent.getDoubleExtra(EXTRA_LON, 0.0)
        }
    }

    private fun initViews() {
        rvSuggestions = findViewById(R.id.rv_art_suggestions)
        rvSuggestions.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        drawOverlay = findViewById(R.id.touch_draw_overlay)
        mapContainer = findViewById(R.id.gps_art_map_container)
        switchSnapRoad = findViewById(R.id.switch_snap_road)
        switchMapGestures = findViewById(R.id.switch_map_gestures)
        etTargetDistance = findViewById(R.id.et_target_distance_km)

        findViewById<TextView>(R.id.tv_btn_home)?.setOnClickListener { finish() }
        findViewById<ImageView>(R.id.btn_close_gps_art)?.setOnClickListener { finish() }
        findViewById<MaterialButton>(R.id.btn_start_run_art)?.setOnClickListener { startActivity(GpsArtMapHelper.buildTrackingIntent(this, activeRoute(), gson)) }
        findViewById<View>(R.id.btn_save_route)?.setOnClickListener { saveCurrentRoute() }
        findViewById<View>(R.id.btn_share_friends)?.setOnClickListener {
            val target = activeRoute() ?: return@setOnClickListener Toast.makeText(this, "Chưa có tuyến đường để chia sẻ", Toast.LENGTH_SHORT).show()
            GpsArtRouteEditorHelper.shareRoute(this, target, areaLabel)
        }
        setupMapControlButtons(); setupDrawingControls()
        rootView()?.let { GpsArtRouteEditorHelper.bindRouteOptionListeners(it, ::togglePickStartPoint, ::resetStartToGps, ::applyRouteOptions) }
        setDrawMode(false)
    }

    private fun togglePickStartPoint() {
        isPickingStartPoint = !isPickingStartPoint; syncRouteOptionUi()
        if (isPickingStartPoint) Toast.makeText(this, "Chạm lên bản đồ để chọn điểm xuất phát", Toast.LENGTH_SHORT).show()
    }
    private fun resetStartToGps() {
        preloadedRoute = null; customStartLat = null; customStartLon = null; isPickingStartPoint = false; syncRouteOptionUi(); reloadSuggestedRoutes()
    }
    private fun applyRouteOptions() {
        val raw = etTargetDistance?.text?.toString()?.trim().orEmpty(); val parsed = GpsArtRouteOptimizer.parseTargetDistanceKm(raw)
        if (raw.isNotEmpty() && (parsed == null || !GpsArtRouteOptimizer.isValidTargetDistanceKm(parsed))) {
            Toast.makeText(this, "Nhập cự ly hợp lệ từ 0.3 đến 50.0 km", Toast.LENGTH_SHORT).show(); return
        }
        targetDistanceKm = parsed; isPickingStartPoint = false; syncRouteOptionUi(); reloadSuggestedRoutes()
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
        findViewById<View>(R.id.btn_draw_pencil)?.setOnClickListener { togglePencilMode() }
        findViewById<View>(R.id.btn_draw_eraser)?.setOnClickListener { eraseDrawing() }
        findViewById<View>(R.id.btn_draw_undo)?.setOnClickListener { if (drawingState.undo()) handleHistoryChange(drawingState.currentPoints()) }
        findViewById<View>(R.id.btn_draw_redo)?.setOnClickListener { if (drawingState.redo()) handleHistoryChange(drawingState.currentPoints()) }
        switchSnapRoad?.setOnCheckedChangeListener { _, _ -> if (isDrawMode) handleHistoryChange(drawingState.currentPoints()) else refreshToolbar() }
        switchMapGestures?.setOnCheckedChangeListener { _, checked -> applyMapGestureSetting(checked) }
        drawOverlay?.onMapTransform = { z, dx, dy -> googleMap?.let { GpsArtMapHelper.applyMapTransform(it, z, dx, dy) } }
        applyMapGestureSetting(switchMapGestures?.isChecked ?: true)
        drawOverlay?.onStrokeFinished = { screenPoints ->
            googleMap?.let { map ->
                val geoPoints = GpsArtRouteEditorHelper.projectPointsToGeo(map, screenPoints)
                if (drawingState.appendStroke(geoPoints)) {
                    val pts = drawingState.currentPoints()
                    if (pts.size == 1) showSinglePointState(pts) else applyDrawingPoints(pts, rollbackOnReject = true)
                }
            }
        }
    }

    private fun togglePencilMode() {
        if (!isDrawMode) { setDrawMode(true); return }
        isCanvasDrawing = !isCanvasDrawing; syncDrawingOverlay(); refreshToolbar()
        Toast.makeText(this, if (isCanvasDrawing) "Đã khóa bản đồ để vẽ tiếp" else "Mở khóa kéo/zoom bản đồ", Toast.LENGTH_SHORT).show()
    }
    private fun syncDrawingOverlay() {
        val active = isDrawMode && isCanvasDrawing
        drawOverlay?.visibility = if (active) View.VISIBLE else View.GONE; drawOverlay?.isDrawingEnabled = active
    }
    private fun setDrawMode(enabled: Boolean) {
        isDrawMode = enabled; isCanvasDrawing = enabled
        if (enabled) { suggestJob?.cancel(); isPickingStartPoint = false } else matchJob?.cancel()
        syncDrawingOverlay(); rootView()?.let { GpsArtRouteEditorHelper.updateModeTabs(it, enabled) }
        syncRouteOptionUi(); refreshToolbar()
        if (enabled) handleHistoryChange(drawingState.currentPoints())
        else { val r = selectedRoute; if (r != null) selectRoute(r) else if (routes.isNotEmpty()) bindRoutes(routes) }
    }
    private fun handleHistoryChange(pts: List<RoutePointDto>) = when {
        pts.size >= 2 -> applyDrawingPoints(pts, rollbackOnReject = false)
        pts.size == 1 -> showSinglePointState(pts)
        else -> clearDrawingUi()
    }
    private fun clearDrawingUi() {
        matchJob?.cancel(); customRoute = null; googleMap?.clear(); refreshToolbar()
        rootView()?.let { GpsArtRouteEditorHelper.resetEmptyDrawingMetrics(it, areaLabel, isSnapEnabled()) }
    }
    private fun showSinglePointState(pts: List<RoutePointDto>) {
        matchJob?.cancel(); customRoute = null; refreshToolbar()
        GpsArtRouteEditorHelper.bindSinglePointUi(rootView(), googleMap, pts, areaLabel, isSnapEnabled())
    }
    private fun eraseDrawing() {
        if (!drawingState.clear()) return
        clearDrawingUi(); findViewById<TextView>(R.id.tv_map_route_badge)?.text = "ĐÃ XÓA NÉT VẼ"
    }

    private fun applyDrawingPoints(rawPoints: List<RoutePointDto>, rollbackOnReject: Boolean = false) {
        matchJob?.cancel(); refreshToolbar()
        if (rawPoints.size < 2) { handleHistoryChange(rawPoints); return }
        if (isSnapEnabled()) {
            rootView()?.let { GpsArtRouteEditorHelper.bindEngineStatus(it, "Đang bám đường phố thật qua OSRM...", 45) }
            findViewById<TextView>(R.id.tv_map_route_badge)?.text = "ĐANG KHỚP ĐƯỜNG..."
        } else {
            googleMap?.let { GpsArtMapHelper.drawCustomPath(it, rawPoints, false, "Tuyến Vẽ Tay") }
        }
        matchJob = lifecycleScope.launch {
            val result = GpsArtRouteEditorHelper.resolveDrawnRoute(rawPoints, areaLabel, isSnapEnabled(), GpsArtRouteOptimizer.MODE_SHORTEST, null, true)
            if (isFinishing || isDestroyed || !isDrawMode) return@launch
            if (result.accepted && result.route != null) {
                customRoute = result.route
                GpsArtRouteEditorHelper.bindRouteVisuals(rootView(), googleMap, result.route, result.isSnapped, areaLabel, result.statusDesc, result.progressPercent, result.routeMode, result.prunedSegments)
            } else {
                if (rollbackOnReject) drawingState.discardLastStroke()
                refreshToolbar()
                val reason = result.errorReason ?: "Không tìm thấy đường đi bộ hợp lệ"
                customRoute = GpsArtRouteEditorHelper.restoreAfterReject(rootView(), googleMap, drawingState.currentPoints(), customRoute, areaLabel, isSnapEnabled(), rollbackOnReject, reason)
                Toast.makeText(this@GpsArtActivity, reason, Toast.LENGTH_LONG).show()
            }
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
        GpsArtMapHelper.configureMapGestures(map, switchMapGestures?.isChecked ?: true)
        map.setOnMapClickListener { latLng -> handleMapStartPick(map, latLng) }
        if (DeviceLocationHelper.hasLocationPermission(this)) {
            val useSelectedFocus = selectedRoute != null && !isDrawMode
            GpsArtMapHelper.enableMyLocationAndFocus(this, map, if (useSelectedFocus) null else currentLat, if (useSelectedFocus) null else currentLon)
        }
        val pts = drawingState.currentPoints()
        when {
            isDrawMode && pts.size >= 2 -> customRoute?.let { GpsArtMapHelper.drawCustomPath(map, it.points, isSnapEnabled(), it.name) }
            isDrawMode && pts.size == 1 -> GpsArtMapHelper.drawCustomPath(map, pts, false, "Điểm xuất phát")
            else -> selectedRoute?.let { GpsArtMapHelper.drawRouteOnMap(map, it) }
        }
    }

    private fun bindPreloadedRoute(route: GpsArtRouteDto) {
        routes = listOf(route) + SavedGpsRouteStore.getSavedRoutes(this).filterNot { it.id == route.id }
        bindRoutes(routes); selectRoute(route)
        val first = route.points.first()
        suggestJob?.cancel()
        suggestJob = lifecycleScope.launch {
            val resolvedArea = withContext(Dispatchers.IO) { DeviceLocationHelper.resolveAreaLabel(this@GpsArtActivity, first.lat, first.lng) }
            if (isFinishing || isDestroyed || preloadedRoute?.id != route.id) return@launch
            areaLabel = resolvedArea; findViewById<TextView>(R.id.tv_map_location_badge)?.text = resolvedArea
            if (!isDrawMode && selectedRoute?.id == route.id) selectRoute(route)
        }
    }

    private fun startLocationFlow() {
        if (!DeviceLocationHelper.hasLocationPermission(this)) {
            locationPermLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)); return
        }
        proceedAfterLocationPermission()
    }
    private fun proceedAfterLocationPermission() {
        val lat = currentLat; val lon = currentLon
        if (lat != null && lon != null) {
            googleMap?.let { GpsArtMapHelper.enableMyLocationAndFocus(this, it, lat, lon) }; loadRealRoutesForLocation(lat, lon)
        } else locateAndLoadRoutes()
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
            currentLat = location.latitude; currentLon = location.longitude
            googleMap?.let { GpsArtMapHelper.enableMyLocationAndFocus(this, it, location.latitude, location.longitude) }
            loadRealRoutesForLocation(location.latitude, location.longitude)
        }
    }

    private fun handleMapStartPick(map: GoogleMap, latLng: LatLng) {
        if (isDrawMode || !isPickingStartPoint) return
        customStartLat = latLng.latitude; customStartLon = latLng.longitude; isPickingStartPoint = false
        GpsArtMapHelper.drawCustomPath(map, listOf(RoutePointDto(latLng.latitude, latLng.longitude)), false, "Điểm xuất phát")
        syncRouteOptionUi()
        Toast.makeText(this, "Đã chọn điểm xuất phát! Nhập độ dài và bấm ĐỀ XUẤT", Toast.LENGTH_SHORT).show()
        if (targetDistanceKm != null) reloadSuggestedRoutes()
    }
    private fun reloadSuggestedRoutes() {
        val la = customStartLat ?: currentLat; val lo = customStartLon ?: currentLon
        if (la != null && lo != null) loadRealRoutesForLocation(la, lo) else startLocationFlow()
    }
    private fun loadRealRoutesForLocation(lat: Double, lon: Double) {
        suggestJob?.cancel()
        if (!isDrawMode) findViewById<TextView>(R.id.tv_map_route_badge)?.text = "ĐANG ĐỀ XUẤT LỘ TRÌNH..."
        suggestJob = lifecycleScope.launch {
            val (resolvedArea, merged) = GpsArtMapHelper.fetchAreaAndRoutes(this@GpsArtActivity, lat, lon, GpsArtRouteOptimizer.MODE_LOW_TRAFFIC, targetDistanceKm)
            if (isFinishing || isDestroyed) return@launch
            areaLabel = resolvedArea; findViewById<TextView>(R.id.tv_map_location_badge)?.text = resolvedArea
            if (merged.isEmpty()) {
                if (!isDrawMode) {
                    findViewById<TextView>(R.id.tv_map_route_badge)?.text = "CHƯA TẢI ĐƯỢC TUYẾN"
                    Toast.makeText(this@GpsArtActivity, "Chưa tải được tuyến đường thật quanh vị trí đã chọn", Toast.LENGTH_LONG).show()
                }
            } else {
                routes = merged
                if (!isDrawMode) bindRoutes(merged)
            }
        }
    }
    private fun bindRoutes(loadedRoutes: List<GpsArtRouteDto>) {
        routes = loadedRoutes; rootView()?.let { GpsArtRouteEditorHelper.bindSuggestionsCount(it, routes.size) }
        rvSuggestions.adapter = ArtSuggestionsAdapter(loadedRoutes.map { GpsArtMapHelper.toSuggestion(it) }) { item ->
            val route = routes.firstOrNull { it.id == item.id } ?: return@ArtSuggestionsAdapter
            if (isDrawMode) setDrawMode(false)
            selectRoute(route); Toast.makeText(this, "Đã chọn: ${route.name}", Toast.LENGTH_SHORT).show()
        }
        if (!isDrawMode) (loadedRoutes.firstOrNull { it.id == requestedRouteId } ?: loadedRoutes.firstOrNull())?.let { selectRoute(it) }
    }
    private fun selectRoute(route: GpsArtRouteDto) {
        selectedRoute = route
        GpsArtRouteEditorHelper.bindSuggestedRouteSelection(rootView(), googleMap, route, areaLabel, GpsArtRouteOptimizer.MODE_LOW_TRAFFIC, targetDistanceKm)
    }
    private fun saveCurrentRoute() {
        val target = activeRoute() ?: return Toast.makeText(this, "Chưa có tuyến đường hợp lệ để lưu", Toast.LENGTH_SHORT).show()
        if (target.points.size < 2) return Toast.makeText(this, "Chưa có tuyến đường hợp lệ để lưu", Toast.LENGTH_SHORT).show()
        val saved = SavedGpsRouteStore.saveRoute(this, target); selectedRoute = saved.firstOrNull() ?: target
        bindRoutes(GpsArtRouteEditorHelper.mergeSavedAndLoaded(saved, routes))
        Toast.makeText(this, "Đã lưu tuyến: ${target.name}", Toast.LENGTH_SHORT).show()
    }
    private fun applyMapGestureSetting(enabled: Boolean) {
        mapContainer?.mapGesturesEnabled = enabled; drawOverlay?.isMapGesturesEnabled = enabled
        googleMap?.let { GpsArtMapHelper.configureMapGestures(it, enabled) }
    }
    private fun activeRoute(): GpsArtRouteDto? = if (isDrawMode) customRoute ?: selectedRoute else selectedRoute ?: customRoute
    private fun isSnapEnabled(): Boolean = switchSnapRoad?.isChecked ?: true
    private fun rootView(): View? = findViewById(R.id.root_layout_gps_art)
    private fun syncRouteOptionUi() {
        rootView()?.let { GpsArtRouteEditorHelper.updateRouteControlsUi(it, isDrawMode, isPickingStartPoint, GpsArtRouteEditorHelper.formatStartPointLabel(customStartLat, customStartLon)) }
    }
    private fun refreshToolbar() {
        rootView()?.let { GpsArtRouteEditorHelper.updateDrawingToolbar(it, isDrawMode, isCanvasDrawing, drawingState.canUndo(), drawingState.canRedo(), drawingState.currentPoints().isNotEmpty()) }
    }
}
