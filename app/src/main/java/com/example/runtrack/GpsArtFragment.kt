package com.example.runtrack

import android.Manifest
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.Fragment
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class GpsArtFragment : Fragment(), OnMapReadyCallback {

    private lateinit var rvSuggestions: RecyclerView
    private var drawOverlay: GpsArtDrawingView? = null
    private var mapContainer: MapTouchInterceptLayout? = null
    private var switchSnapRoad: SwitchCompat? = null
    private var switchMapGestures: SwitchCompat? = null
    private var etTargetDistance: EditText? = null
    private var googleMap: GoogleMap? = null
    private var routes: List<GpsArtRouteDto> = emptyList()
    private var selectedRoute: GpsArtRouteDto? = null
    private var customRoute: GpsArtRouteDto? = null
    private var currentLat: Double? = null
    private var currentLon: Double? = null
    private var areaLabel: String = "Vị trí của bạn"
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
        if (granted) locateAndLoadRoutes()
        else {
            view?.findViewById<TextView>(R.id.tv_map_route_badge)?.text = "CHƯA CÓ QUYỀN GPS"
            context?.let { Toast.makeText(it, "Vui lòng cấp quyền vị trí để gợi ý tuyến chạy thật", Toast.LENGTH_LONG).show() }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? =
        inflater.inflate(R.layout.fragment_gps_art, container, false)
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initViews(view); attachGoogleMap()
        GpsArtMapHelper.setupBottomNavigation(requireContext(), view.findViewById(R.id.bottom_navigation), false)
        startLocationFlow()
    }
    override fun onDestroyView() {
        cancelLocationRequest?.invoke(); matchJob?.cancel(); suggestJob?.cancel()
        drawOverlay = null; mapContainer = null; switchSnapRoad = null; switchMapGestures = null
        etTargetDistance = null; googleMap = null; super.onDestroyView()
    }

    private fun initViews(view: View) {
        rvSuggestions = view.findViewById(R.id.rv_art_suggestions)
        rvSuggestions.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        drawOverlay = view.findViewById(R.id.touch_draw_overlay)
        mapContainer = view.findViewById(R.id.gps_art_map_container)
        switchSnapRoad = view.findViewById(R.id.switch_snap_road)
        switchMapGestures = view.findViewById(R.id.switch_map_gestures)
        etTargetDistance = view.findViewById(R.id.et_target_distance_km)

        view.findViewById<TextView>(R.id.tv_btn_home)?.setOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }
        view.findViewById<ImageView>(R.id.btn_close_gps_art)?.setOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }
        view.findViewById<MaterialButton>(R.id.btn_start_run_art)?.setOnClickListener { startTrackingWithActiveRoute() }
        view.findViewById<View>(R.id.btn_save_route)?.setOnClickListener { saveCurrentRoute() }
        view.findViewById<View>(R.id.btn_share_friends)?.setOnClickListener { shareCurrentRoute() }
        setupMapControlButtons(view)
        setupDrawingControls(view)
        GpsArtRouteEditorHelper.bindRouteOptionListeners(view, ::togglePickStartPoint, ::resetStartToGps, ::applyRouteOptions)
        setDrawMode(false)
    }

    private fun togglePickStartPoint() {
        isPickingStartPoint = !isPickingStartPoint; syncRouteOptionUi()
        if (isPickingStartPoint) context?.let { Toast.makeText(it, "Chạm lên bản đồ để chọn điểm xuất phát", Toast.LENGTH_SHORT).show() }
    }
    private fun resetStartToGps() {
        customStartLat = null; customStartLon = null; isPickingStartPoint = false; syncRouteOptionUi(); reloadSuggestedRoutes()
    }
    private fun applyRouteOptions() {
        val raw = etTargetDistance?.text?.toString()?.trim().orEmpty(); val parsed = GpsArtRouteOptimizer.parseTargetDistanceKm(raw)
        if (raw.isNotEmpty() && (parsed == null || !GpsArtRouteOptimizer.isValidTargetDistanceKm(parsed))) {
            context?.let { Toast.makeText(it, "Nhập cự ly hợp lệ từ 0.3 đến 50.0 km", Toast.LENGTH_SHORT).show() }; return
        }
        targetDistanceKm = parsed; isPickingStartPoint = false; syncRouteOptionUi(); reloadSuggestedRoutes()
    }

    private fun setupMapControlButtons(view: View) {
        view.findViewById<View>(R.id.btn_gps_art_zoom_in)?.setOnClickListener { googleMap?.animateCamera(CameraUpdateFactory.zoomIn()) }
        view.findViewById<View>(R.id.btn_gps_art_zoom_out)?.setOnClickListener { googleMap?.animateCamera(CameraUpdateFactory.zoomOut()) }
        view.findViewById<View>(R.id.btn_gps_art_location)?.setOnClickListener {
            val la = currentLat; val lo = currentLon
            if (la != null && lo != null) googleMap?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(la, lo), 15.8f))
            else startLocationFlow()
        }
    }

    private fun setupDrawingControls(view: View) {
        view.findViewById<View>(R.id.tab_draw_manual)?.setOnClickListener { setDrawMode(true) }
        view.findViewById<View>(R.id.tab_load_ai_sample)?.setOnClickListener { setDrawMode(false) }
        view.findViewById<View>(R.id.btn_draw_pencil)?.setOnClickListener { togglePencilMode() }
        view.findViewById<View>(R.id.btn_draw_eraser)?.setOnClickListener { eraseDrawing() }
        view.findViewById<View>(R.id.btn_draw_undo)?.setOnClickListener { if (drawingState.undo()) handleHistoryChange(drawingState.currentPoints()) }
        view.findViewById<View>(R.id.btn_draw_redo)?.setOnClickListener { if (drawingState.redo()) handleHistoryChange(drawingState.currentPoints()) }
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
        isCanvasDrawing = !isCanvasDrawing
        syncDrawingOverlay(); refreshToolbar()
        val msg = if (isCanvasDrawing) "Đã khóa bản đồ để vẽ tiếp" else "Mở khóa kéo/zoom bản đồ"
        context?.let { Toast.makeText(it, msg, Toast.LENGTH_SHORT).show() }
    }

    private fun syncDrawingOverlay() {
        val active = isDrawMode && isCanvasDrawing
        drawOverlay?.visibility = if (active) View.VISIBLE else View.GONE
        drawOverlay?.isDrawingEnabled = active
    }

    private fun setDrawMode(enabled: Boolean) {
        isDrawMode = enabled; isCanvasDrawing = enabled
        if (enabled) { suggestJob?.cancel(); isPickingStartPoint = false } else matchJob?.cancel()
        syncDrawingOverlay(); view?.let { GpsArtRouteEditorHelper.updateModeTabs(it, enabled) }
        syncRouteOptionUi(); refreshToolbar()
        if (enabled) handleHistoryChange(drawingState.currentPoints())
        else { val r = selectedRoute; if (r != null) selectRoute(r) else if (routes.isNotEmpty()) bindRoutes(routes) }
    }

    private fun handleHistoryChange(pts: List<RoutePointDto>) {
        when {
            pts.size >= 2 -> applyDrawingPoints(pts, rollbackOnReject = false)
            pts.size == 1 -> showSinglePointState(pts)
            else -> clearDrawingUi()
        }
    }

    private fun clearDrawingUi() {
        matchJob?.cancel(); customRoute = null; googleMap?.clear(); refreshToolbar()
        view?.let { GpsArtRouteEditorHelper.resetEmptyDrawingMetrics(it, areaLabel, isSnapEnabled()) }
    }

    private fun showSinglePointState(pts: List<RoutePointDto>) {
        matchJob?.cancel(); customRoute = null; refreshToolbar()
        GpsArtRouteEditorHelper.bindSinglePointUi(view, googleMap, pts, areaLabel, isSnapEnabled())
    }

    private fun eraseDrawing() {
        if (!drawingState.clear()) return
        clearDrawingUi()
        view?.findViewById<TextView>(R.id.tv_map_route_badge)?.text = "ĐÃ XÓA NÉT VẼ"
    }

    private fun applyDrawingPoints(rawPoints: List<RoutePointDto>, rollbackOnReject: Boolean = false) {
        matchJob?.cancel(); refreshToolbar()
        if (rawPoints.size < 2) { handleHistoryChange(rawPoints); return }
        if (isSnapEnabled()) {
            view?.let { GpsArtRouteEditorHelper.bindEngineStatus(it, "Đang bám đường phố thật qua OSRM...", 45) }
            view?.findViewById<TextView>(R.id.tv_map_route_badge)?.text = "ĐANG KHỚP ĐƯỜNG..."
        } else {
            googleMap?.let { GpsArtMapHelper.drawCustomPath(it, rawPoints, false, "Tuyến Vẽ Tay") }
        }
        matchJob = viewLifecycleOwner.lifecycleScope.launch {
            val result = GpsArtRouteEditorHelper.resolveDrawnRoute(rawPoints, areaLabel, isSnapEnabled(), GpsArtRouteOptimizer.MODE_SHORTEST, null, true)
            if (!isAdded || !isDrawMode) return@launch
            if (result.accepted && result.route != null) {
                customRoute = result.route
                GpsArtRouteEditorHelper.bindRouteVisuals(view, googleMap, result.route, result.isSnapped, areaLabel, result.statusDesc, result.progressPercent, result.routeMode, result.prunedSegments)
            } else {
                if (rollbackOnReject) drawingState.discardLastStroke()
                refreshToolbar()
                val reason = result.errorReason ?: "Không tìm thấy đường đi bộ hợp lệ"
                customRoute = GpsArtRouteEditorHelper.restoreAfterReject(view, googleMap, drawingState.currentPoints(), customRoute, areaLabel, isSnapEnabled(), rollbackOnReject, reason)
                context?.let { Toast.makeText(it, reason, Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun attachGoogleMap() {
        val existing = childFragmentManager.findFragmentById(R.id.gps_art_map_container) as? SupportMapFragment
        val mapFragment = existing ?: SupportMapFragment.newInstance().also {
            childFragmentManager.beginTransaction().replace(R.id.gps_art_map_container, it).commit()
        }
        mapFragment.getMapAsync(this)
    }

    override fun onMapReady(map: GoogleMap) {
        googleMap = map
        GpsArtMapHelper.configureMapGestures(map, switchMapGestures?.isChecked ?: true)
        map.setOnMapClickListener { latLng -> handleMapStartPick(map, latLng) }
        context?.let { GpsArtMapHelper.enableMyLocationAndFocus(it, map, currentLat, currentLon) }
        val pts = drawingState.currentPoints()
        when {
            isDrawMode && pts.size >= 2 -> customRoute?.let { GpsArtMapHelper.drawCustomPath(map, it.points, isSnapEnabled(), it.name) }
            isDrawMode && pts.size == 1 -> GpsArtMapHelper.drawCustomPath(map, pts, false, "Điểm xuất phát")
            else -> selectedRoute?.let { GpsArtMapHelper.drawRouteOnMap(map, it) }
        }
    }

    private fun startLocationFlow() {
        val ctx = context ?: return
        if (DeviceLocationHelper.hasLocationPermission(ctx)) locateAndLoadRoutes()
        else locationPermLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    private fun locateAndLoadRoutes() {
        val ctx = context ?: return
        cancelLocationRequest?.invoke()
        cancelLocationRequest = DeviceLocationHelper.requestCurrentLocation(ctx) { location ->
            if (!isAdded) return@requestCurrentLocation
            if (location == null) {
                view?.findViewById<TextView>(R.id.tv_map_route_badge)?.text = "KHÔNG LẤY ĐƯỢC GPS"
                Toast.makeText(ctx, "Hãy bật GPS trên điện thoại để tải bản đồ và tuyến thật", Toast.LENGTH_LONG).show()
                bindRoutes(SavedGpsRouteStore.getSavedRoutes(ctx))
                return@requestCurrentLocation
            }
            currentLat = location.latitude; currentLon = location.longitude
            googleMap?.let { GpsArtMapHelper.enableMyLocationAndFocus(ctx, it, location.latitude, location.longitude) }
            loadRealRoutesForLocation(location.latitude, location.longitude)
        }
    }

    private fun handleMapStartPick(map: GoogleMap, latLng: LatLng) {
        if (isDrawMode || !isPickingStartPoint) return
        customStartLat = latLng.latitude; customStartLon = latLng.longitude; isPickingStartPoint = false
        GpsArtMapHelper.drawCustomPath(map, listOf(RoutePointDto(latLng.latitude, latLng.longitude)), false, "Điểm xuất phát")
        syncRouteOptionUi()
        context?.let { Toast.makeText(it, "Đã chọn điểm xuất phát! Nhập độ dài và bấm ĐỀ XUẤT", Toast.LENGTH_SHORT).show() }
        if (targetDistanceKm != null) reloadSuggestedRoutes()
    }

    private fun reloadSuggestedRoutes() {
        val la = customStartLat ?: currentLat; val lo = customStartLon ?: currentLon
        if (la != null && lo != null) loadRealRoutesForLocation(la, lo)
        else startLocationFlow()
    }

    private fun loadRealRoutesForLocation(lat: Double, lon: Double) {
        val ctx = context ?: return
        suggestJob?.cancel()
        if (!isDrawMode) view?.findViewById<TextView>(R.id.tv_map_route_badge)?.text = "ĐANG ĐỀ XUẤT LỘ TRÌNH..."
        suggestJob = viewLifecycleOwner.lifecycleScope.launch {
            val (resolvedArea, merged) = GpsArtMapHelper.fetchAreaAndRoutes(ctx, lat, lon, GpsArtRouteOptimizer.MODE_LOW_TRAFFIC, targetDistanceKm)
            if (!isAdded) return@launch
            areaLabel = resolvedArea; view?.findViewById<TextView>(R.id.tv_map_location_badge)?.text = resolvedArea
            if (merged.isEmpty()) {
                if (!isDrawMode) {
                    view?.findViewById<TextView>(R.id.tv_map_route_badge)?.text = "CHƯA TẢI ĐƯỢC TUYẾN"
                    Toast.makeText(ctx, "Chưa tải được tuyến đường thật quanh vị trí đã chọn", Toast.LENGTH_LONG).show()
                }
            } else {
                routes = merged
                if (!isDrawMode) bindRoutes(merged)
            }
        }
    }

    private fun bindRoutes(loadedRoutes: List<GpsArtRouteDto>) {
        routes = loadedRoutes
        view?.let { GpsArtRouteEditorHelper.bindSuggestionsCount(it, routes.size) }
        rvSuggestions.adapter = ArtSuggestionsAdapter(loadedRoutes.map { GpsArtMapHelper.toSuggestion(it) }) { item ->
            val route = routes.firstOrNull { it.id == item.id } ?: return@ArtSuggestionsAdapter
            if (isDrawMode) setDrawMode(false)
            selectRoute(route)
            Toast.makeText(requireContext(), "Đã chọn: ${route.name}", Toast.LENGTH_SHORT).show()
        }
        if (!isDrawMode) loadedRoutes.firstOrNull()?.let { selectRoute(it) }
    }

    private fun selectRoute(route: GpsArtRouteDto) {
        selectedRoute = route
        GpsArtRouteEditorHelper.bindSuggestedRouteSelection(view, googleMap, route, areaLabel, GpsArtRouteOptimizer.MODE_LOW_TRAFFIC, targetDistanceKm)
    }
    private fun saveCurrentRoute() {
        val ctx = context ?: return; val target = activeRoute()
        if (target == null || target.points.size < 2) {
            Toast.makeText(ctx, "Chưa có tuyến đường hợp lệ để lưu", Toast.LENGTH_SHORT).show(); return
        }
        val saved = SavedGpsRouteStore.saveRoute(ctx, target); selectedRoute = saved.firstOrNull() ?: target
        bindRoutes(GpsArtRouteEditorHelper.mergeSavedAndLoaded(saved, routes))
        Toast.makeText(ctx, "Đã lưu tuyến: ${target.name}", Toast.LENGTH_SHORT).show()
    }
    private fun shareCurrentRoute() {
        val ctx = context ?: return
        val target = activeRoute() ?: return Toast.makeText(ctx, "Chưa có tuyến đường để chia sẻ", Toast.LENGTH_SHORT).show()
        GpsArtRouteEditorHelper.shareRoute(ctx, target, areaLabel)
    }
    private fun startTrackingWithActiveRoute() = startActivity(GpsArtMapHelper.buildTrackingIntent(requireContext(), activeRoute(), gson))
    private fun applyMapGestureSetting(enabled: Boolean) {
        mapContainer?.mapGesturesEnabled = enabled; drawOverlay?.isMapGesturesEnabled = enabled
        googleMap?.let { GpsArtMapHelper.configureMapGestures(it, enabled) }
    }
    private fun activeRoute(): GpsArtRouteDto? = if (isDrawMode) customRoute ?: selectedRoute else selectedRoute ?: customRoute
    private fun isSnapEnabled(): Boolean = switchSnapRoad?.isChecked ?: true
    private fun syncRouteOptionUi() {
        view?.let { GpsArtRouteEditorHelper.updateRouteControlsUi(it, isDrawMode, isPickingStartPoint, GpsArtRouteEditorHelper.formatStartPointLabel(customStartLat, customStartLon)) }
    }
    private fun refreshToolbar() {
        view?.let { GpsArtRouteEditorHelper.updateDrawingToolbar(it, isDrawMode, isCanvasDrawing, drawingState.canUndo(), drawingState.canRedo(), drawingState.currentPoints().isNotEmpty()) }
    }
}
