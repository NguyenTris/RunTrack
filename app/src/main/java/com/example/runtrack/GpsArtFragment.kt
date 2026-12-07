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
import androidx.fragment.app.Fragment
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

class GpsArtFragment : Fragment(), OnMapReadyCallback {

    private lateinit var rvSuggestions: RecyclerView
    private var googleMap: GoogleMap? = null
    private var routes: List<GpsArtRouteDto> = emptyList()
    private var selectedRoute: GpsArtRouteDto? = null
    private var currentLat: Double? = null
    private var currentLon: Double? = null
    private var areaLabel: String = "Vị trí của bạn"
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
            view?.findViewById<TextView>(R.id.tv_map_route_badge)?.text = "CHƯA CÓ QUYỀN GPS"
            Toast.makeText(requireContext(), "Vui lòng cấp quyền vị trí để gợi ý tuyến chạy thật", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? = inflater.inflate(R.layout.fragment_gps_art, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initViews(view)
        attachGoogleMap()
        setupBottomNavigation(view)
        startLocationFlow()
    }

    override fun onDestroyView() {
        cancelLocationRequest?.invoke()
        super.onDestroyView()
    }

    private fun initViews(view: View) {
        rvSuggestions = view.findViewById(R.id.rv_art_suggestions)
        rvSuggestions.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)

        view.findViewById<TextView>(R.id.tv_btn_home)?.setOnClickListener {
            requireActivity().onBackPressedDispatcher.onBackPressed()
        }
        view.findViewById<ImageView>(R.id.btn_close_gps_art)?.setOnClickListener {
            requireActivity().onBackPressedDispatcher.onBackPressed()
        }
        view.findViewById<MaterialButton>(R.id.btn_start_run_art)?.setOnClickListener {
            startTrackingWithSelectedRoute()
        }
        view.findViewById<View>(R.id.btn_gps_art_zoom_in)?.setOnClickListener {
            googleMap?.animateCamera(CameraUpdateFactory.zoomIn())
        }
        view.findViewById<View>(R.id.btn_gps_art_zoom_out)?.setOnClickListener {
            googleMap?.animateCamera(CameraUpdateFactory.zoomOut())
        }
        view.findViewById<View>(R.id.btn_gps_art_location)?.setOnClickListener {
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
        val existing = childFragmentManager.findFragmentById(R.id.gps_art_map_container) as? SupportMapFragment
        val mapFragment = existing ?: SupportMapFragment.newInstance().also {
            childFragmentManager.beginTransaction()
                .replace(R.id.gps_art_map_container, it)
                .commit()
        }
        mapFragment.getMapAsync(this)
    }

    override fun onMapReady(map: GoogleMap) {
        googleMap = map
        map.uiSettings.isZoomControlsEnabled = false
        context?.let { GpsArtMapHelper.enableMyLocationAndFocus(it, map, currentLat, currentLon) }
        selectedRoute?.let { GpsArtMapHelper.drawRouteOnMap(map, it) }
    }

    private fun startLocationFlow() {
        val ctx = context ?: return
        if (DeviceLocationHelper.hasLocationPermission(ctx)) {
            locateAndLoadRoutes()
        } else {
            locationPermLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            )
        }
    }

    private fun locateAndLoadRoutes() {
        val ctx = context ?: return
        cancelLocationRequest?.invoke()
        cancelLocationRequest = DeviceLocationHelper.requestCurrentLocation(ctx) { location ->
            if (!isAdded) return@requestCurrentLocation
            if (location == null) {
                view?.findViewById<TextView>(R.id.tv_map_route_badge)?.text = "KHÔNG LẤY ĐƯỢC GPS"
                Toast.makeText(ctx, "Hãy bật GPS trên điện thoại để tải bản đồ và tuyến thật", Toast.LENGTH_LONG).show()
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
            val resolvedArea = withContext(Dispatchers.IO) {
                DeviceLocationHelper.resolveAreaLabel(ctx, lat, lon)
            }
            if (!isAdded) return@launch
            areaLabel = resolvedArea
            view?.findViewById<TextView>(R.id.tv_map_location_badge)?.text = resolvedArea

            val loaded = try {
                val res = withContext(Dispatchers.IO) {
                    ApiClient.instance.getGpsArtRoutes(lat = lat, lon = lon, city = resolvedArea)
                }
                if (res.isSuccessful && !res.body().isNullOrEmpty()) res.body()!! else emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            if (!isAdded) return@launch
            if (loaded.isEmpty()) {
                view?.findViewById<TextView>(R.id.tv_map_route_badge)?.text = "CHƯA TẢI ĐƯỢC TUYẾN"
                Toast.makeText(ctx, "Chưa tải được tuyến đường thật quanh vị trí của bạn", Toast.LENGTH_LONG).show()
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
            Toast.makeText(requireContext(), "Đã chọn: ${route.name}", Toast.LENGTH_SHORT).show()
        }
        loadedRoutes.firstOrNull()?.let { selectRoute(it) }
    }

    private fun selectRoute(route: GpsArtRouteDto) {
        selectedRoute = route
        view?.let { GpsArtMapHelper.bindRouteMetrics(it, route, areaLabel) }
        googleMap?.let { GpsArtMapHelper.drawRouteOnMap(it, route) }
    }

    private fun startTrackingWithSelectedRoute() {
        val intent = Intent(requireContext(), TrackingActivity::class.java)
        selectedRoute?.let { route ->
            intent.putExtra(TrackingActivity.EXTRA_ROUTE_NAME, route.name)
            intent.putExtra(TrackingActivity.EXTRA_ROUTE_POINTS_JSON, gson.toJson(route.points))
        }
        startActivity(intent)
    }

    private fun setupBottomNavigation(view: View) {
        val bottomNav = view.findViewById<BottomNavigationView>(R.id.bottom_navigation)
        bottomNav?.selectedItemId = R.id.nav_tracking
        bottomNav?.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_activity -> {
                    startActivity(Intent(requireContext(), DashboardActivity::class.java))
                    true
                }
                R.id.nav_tracking -> {
                    com.example.runtrack.util.ActiveRunManager.handleTrackingTabClick(requireContext()) {
                        bottomNav.selectedItemId = R.id.nav_activity
                    }
                    true
                }
                R.id.nav_leaderboard -> {
                    startActivity(Intent(requireContext(), LeaderboardActivity::class.java))
                    true
                }
                R.id.nav_profile -> {
                    startActivity(Intent(requireContext(), ProfileActivity::class.java))
                    true
                }
                else -> false
            }
        }
    }
}
