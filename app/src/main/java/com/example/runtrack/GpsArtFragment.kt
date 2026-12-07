package com.example.runtrack

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.gson.Gson
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class GpsArtFragment : Fragment(), OnMapReadyCallback {

    private lateinit var rvSuggestions: RecyclerView
    private var drawOverlay: GpsArtDrawingView? = null
    private var switchSnapRoad: SwitchCompat? = null
    private var googleMap: GoogleMap? = null
    private var routes: List<GpsArtRouteDto> = emptyList()
    private var selectedRoute: GpsArtRouteDto? = null
    private var customRoute: GpsArtRouteDto? = null
    private var currentLat: Double? = null
    private var currentLon: Double? = null
    private var areaLabel: String = "Vị trí của bạn"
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
            locateAndLoadRoutes()
        } else {
            view?.findViewById<TextView>(R.id.tv_map_route_badge)?.text = "CHƯA CÓ QUYỀN GPS"
            context?.let { Toast.makeText(it, "Vui lòng cấp quyền vị trí để gợi ý tuyến chạy thật", Toast.LENGTH_LONG).show() }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? =
        inflater.inflate(R.layout.fragment_gps_art, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initViews(view)
        attachGoogleMap()
        setupBottomNavigation(view)
        startLocationFlow()
    }

    override fun onDestroyView() {
        cancelLocationRequest?.invoke()
        matchJob?.cancel()
        drawOverlay = null
        switchSnapRoad = null
        googleMap = null
        super.onDestroyView()
    }

    private fun initViews(view: View) {
        rvSuggestions = view.findViewById(R.id.rv_art_suggestions)
        rvSuggestions.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        drawOverlay = view.findViewById(R.id.touch_draw_overlay)
        switchSnapRoad = view.findViewById(R.id.switch_snap_road)

        view.findViewById<TextView>(R.id.tv_btn_home)?.setOnClickListener {
            requireActivity().onBackPressedDispatcher.onBackPressed()
        }
        view.findViewById<ImageView>(R.id.btn_close_gps_art)?.setOnClickListener {
            requireActivity().onBackPressedDispatcher.onBackPressed()
        }
        view.findViewById<MaterialButton>(R.id.btn_start_run_art)?.setOnClickListener { startTrackingWithActiveRoute() }
        view.findViewById<View>(R.id.btn_save_route)?.setOnClickListener { saveCurrentRoute() }
        view.findViewById<View>(R.id.btn_share_friends)?.setOnClickListener { shareCurrentRoute() }
        setupMapControlButtons(view)
        setupDrawingControls(view)
        setDrawMode(false)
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
        view.findViewById<View>(R.id.btn_draw_pencil)?.setOnClickListener { setDrawMode(true) }
        view.findViewById<View>(R.id.btn_draw_eraser)?.setOnClickListener { eraseDrawing() }
        view.findViewById<View>(R.id.btn_draw_undo)?.setOnClickListener { if (drawingState.undo()) applyDrawingPoints(drawingState.currentPoints()) }
        view.findViewById<View>(R.id.btn_draw_redo)?.setOnClickListener { if (drawingState.redo()) applyDrawingPoints(drawingState.currentPoints()) }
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
        view?.let { GpsArtRouteEditorHelper.updateModeTabs(it, enabled) }
        refreshToolbar()
        if (enabled) {
            val pts = drawingState.currentPoints()
            if (pts.size >= 2) applyDrawingPoints(pts)
            else view?.let { GpsArtRouteEditorHelper.resetEmptyDrawingMetrics(it, areaLabel, isSnapEnabled()) }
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
        view?.let { GpsArtRouteEditorHelper.resetEmptyDrawingMetrics(it, areaLabel, isSnapEnabled()) }
        view?.findViewById<TextView>(R.id.tv_map_route_badge)?.text = "ĐÃ XÓA NÉT VẼ"
    }

    private fun applyDrawingPoints(rawPoints: List<RoutePointDto>) {
        matchJob?.cancel()
        refreshToolbar()
        if (rawPoints.size < 2) {
            customRoute = null
            googleMap?.clear()
            view?.let { GpsArtRouteEditorHelper.resetEmptyDrawingMetrics(it, areaLabel, isSnapEnabled()) }
            return
        }
        googleMap?.let { GpsArtMapHelper.drawCustomPath(it, rawPoints, false, "Tuyến Vẽ Tay") }
        if (isSnapEnabled()) {
            view?.let { GpsArtRouteEditorHelper.bindEngineStatus(it, "Đang bám đường phố thật qua OSRM...", 45) }
            view?.findViewById<TextView>(R.id.tv_map_route_badge)?.text = "ĐANG KHỚP ĐƯỜNG..."
        }
        matchJob = viewLifecycleOwner.lifecycleScope.launch {
            val result = GpsArtRouteEditorHelper.resolveDrawnRoute(rawPoints, areaLabel, isSnapEnabled())
            if (!isAdded) return@launch
            bindCustomRouteResult(result)
        }
    }

    private fun bindCustomRouteResult(result: DrawnRouteResolution) {
        customRoute = result.route
        googleMap?.let { GpsArtMapHelper.drawCustomPath(it, result.route.points, result.isSnapped, result.route.name) }
        view?.let { root ->
            GpsArtMapHelper.bindRouteMetrics(root, result.route, areaLabel, result.isSnapped)
            GpsArtRouteEditorHelper.bindTerrainSummary(root, result.route, result.isSnapped)
            GpsArtRouteEditorHelper.bindEngineStatus(root, result.statusDesc, result.progressPercent)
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
        map.uiSettings.isZoomControlsEnabled = false
        context?.let { GpsArtMapHelper.enableMyLocationAndFocus(it, map, currentLat, currentLon) }
        if (isDrawMode && drawingState.currentPoints().size >= 2) {
            customRoute?.let { GpsArtMapHelper.drawCustomPath(map, it.points, isSnapEnabled(), it.name) }
        } else {
            selectedRoute?.let { GpsArtMapHelper.drawRouteOnMap(map, it) }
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
            currentLat = location.latitude
            currentLon = location.longitude
            googleMap?.let { GpsArtMapHelper.enableMyLocationAndFocus(ctx, it, location.latitude, location.longitude) }
            loadRealRoutesForLocation(location.latitude, location.longitude)
        }
    }

    private fun loadRealRoutesForLocation(lat: Double, lon: Double) {
        val ctx = context ?: return
        view?.findViewById<TextView>(R.id.tv_map_route_badge)?.text = "ĐANG TÍNH TUYẾN ĐƯỜNG THẬT..."
        viewLifecycleOwner.lifecycleScope.launch {
            val (resolvedArea, merged) = GpsArtMapHelper.fetchAreaAndRoutes(ctx, lat, lon)
            if (!isAdded) return@launch
            areaLabel = resolvedArea
            view?.findViewById<TextView>(R.id.tv_map_location_badge)?.text = resolvedArea
            if (merged.isEmpty()) {
                view?.findViewById<TextView>(R.id.tv_map_route_badge)?.text = "CHƯA TẢI ĐƯỢC TUYẾN"
                Toast.makeText(ctx, "Chưa tải được tuyến đường thật quanh vị trí của bạn", Toast.LENGTH_LONG).show()
            } else {
                bindRoutes(merged)
            }
        }
    }

    private fun bindRoutes(loadedRoutes: List<GpsArtRouteDto>) {
        routes = loadedRoutes
        view?.let { GpsArtRouteEditorHelper.bindSuggestionsCount(it, routes.size) }
        val suggestions = loadedRoutes.map { GpsArtMapHelper.toSuggestion(it) }
        rvSuggestions.adapter = ArtSuggestionsAdapter(suggestions) { item ->
            val route = routes.firstOrNull { it.id == item.id } ?: return@ArtSuggestionsAdapter
            if (isDrawMode) setDrawMode(false)
            selectRoute(route)
            Toast.makeText(requireContext(), "Đã chọn: ${route.name}", Toast.LENGTH_SHORT).show()
        }
        if (!isDrawMode) loadedRoutes.firstOrNull()?.let { selectRoute(it) }
    }

    private fun selectRoute(route: GpsArtRouteDto) {
        selectedRoute = route
        view?.let { root ->
            GpsArtMapHelper.bindRouteMetrics(root, route, areaLabel, true)
            GpsArtRouteEditorHelper.bindTerrainSummary(root, route, true)
            GpsArtRouteEditorHelper.bindEngineStatus(root, "Tuyến GPS thật quanh $areaLabel (${route.points.size} tọa độ).", 100)
        }
        googleMap?.let { GpsArtMapHelper.drawRouteOnMap(it, route) }
    }

    private fun saveCurrentRoute() {
        val ctx = context ?: return
        val target = activeRoute()
        if (target == null || target.points.size < 2) {
            Toast.makeText(ctx, "Chưa có tuyến đường hợp lệ để lưu", Toast.LENGTH_SHORT).show()
            return
        }
        val saved = SavedGpsRouteStore.saveRoute(ctx, target)
        val merged = GpsArtRouteEditorHelper.mergeSavedAndLoaded(saved, routes)
        selectedRoute = target
        bindRoutes(merged)
        Toast.makeText(ctx, "Đã lưu tuyến: ${target.name}", Toast.LENGTH_SHORT).show()
    }

    private fun shareCurrentRoute() {
        val ctx = context ?: return
        val target = activeRoute()
        if (target == null) {
            Toast.makeText(ctx, "Chưa có tuyến đường để chia sẻ", Toast.LENGTH_SHORT).show()
            return
        }
        GpsArtRouteEditorHelper.shareRoute(ctx, target, areaLabel)
    }

    private fun startTrackingWithActiveRoute() {
        startActivity(GpsArtMapHelper.buildTrackingIntent(requireContext(), activeRoute(), gson))
    }

    private fun activeRoute(): GpsArtRouteDto? = if (isDrawMode) customRoute ?: selectedRoute else selectedRoute ?: customRoute
    private fun isSnapEnabled(): Boolean = switchSnapRoad?.isChecked ?: true
    private fun refreshToolbar() {
        view?.let { GpsArtRouteEditorHelper.updateDrawingToolbar(it, isDrawMode, drawingState.canUndo(), drawingState.canRedo(), drawingState.currentPoints().isNotEmpty()) }
    }

    private fun setupBottomNavigation(view: View) {
        val bottomNav = view.findViewById<BottomNavigationView>(R.id.bottom_navigation) ?: return
        bottomNav.selectedItemId = R.id.nav_tracking
        bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_activity -> { startActivity(Intent(requireContext(), DashboardActivity::class.java)); true }
                R.id.nav_tracking -> { com.example.runtrack.util.ActiveRunManager.handleTrackingTabClick(requireContext()) { bottomNav.selectedItemId = R.id.nav_activity }; true }
                R.id.nav_leaderboard -> { startActivity(Intent(requireContext(), LeaderboardActivity::class.java)); true }
                R.id.nav_profile -> { startActivity(Intent(requireContext(), ProfileActivity::class.java)); true }
                else -> false
            }
        }
    }
}
