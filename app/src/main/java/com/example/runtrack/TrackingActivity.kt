package com.example.runtrack

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.util.Log
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.example.runtrack.navigation.NavigationUpdate
import com.example.runtrack.navigation.RouteNavigationEngine
import com.example.runtrack.navigation.TrackingNavigationOverlayHelper
import com.example.runtrack.navigation.VoiceGuidanceManager
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.model.dashboard.ActivityCreateRequest
import com.example.runtrack.network.model.dashboard.RoutePointDto
import com.example.runtrack.util.ActiveRunManager
import com.example.runtrack.util.UnitUtils
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.OnMapReadyCallback
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.JointType
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.Polyline
import com.google.android.gms.maps.model.PolylineOptions
import com.google.android.gms.maps.model.RoundCap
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

class TrackingActivity : BaseActivity(), OnMapReadyCallback {

    companion object {
        const val EXTRA_ROUTE_NAME = "EXTRA_ROUTE_NAME"
        const val EXTRA_ROUTE_POINTS_JSON = "EXTRA_ROUTE_POINTS_JSON"
        private const val PREFS_NAME = "runtrack_run_preferences"
    }

    private var isPaused = false
    private var isAutoPaused = false
    private var isStopping = false
    private var elapsedSeconds = 0
    private var timerJob: Job? = null

    private var tvDistanceValue: TextView? = null
    private var tvDistanceUnitLabel: TextView? = null

    // Preferences Settings
    private var isAudioCuesEnabled = true
    private var audioCueInterval = 1.0
    private var gpsAccuracyMode = "BALANCED_STREET"
    private var isAutoPauseEnabled = true
    private var unitSystem = "METRIC"
    private var isImperial = false

    // TextToSpeech for Voice Cues
    private var textToSpeech: TextToSpeech? = null
    private var isTtsReady = false
    private var lastSpeechLapIndex = 0

    // HUD Config & Dynamic metric cards
    private var vibrator: android.os.Vibrator? = null
    private var shouldVibrate1Km = true
    private var lastVibratedKmInt = 0

    private var configuredMetrics: List<com.example.runtrack.util.HudMetricType> = emptyList()

    private var tvBox1Label: TextView? = null
    private var tvBox1Value: TextView? = null
    private var tvBox1Sub: TextView? = null

    private var tvBox2Label: TextView? = null
    private var tvBox2Value: TextView? = null
    private var tvBox2Sub: TextView? = null

    private var tvBox3Label: TextView? = null
    private var tvBox3Value: TextView? = null
    private var tvBox3Sub: TextView? = null

    private var googleMap: GoogleMap? = null
    private var livePolyline: Polyline? = null
    private var routeName: String? = null
    private var guidePoints: List<RoutePointDto> = emptyList()

    // Turn-by-turn navigation & voice guidance
    private var navEngine: RouteNavigationEngine? = null
    private var voiceGuidance: VoiceGuidanceManager? = null
    private val navOverlay = TrackingNavigationOverlayHelper()
    private var lastNavUpdate: NavigationUpdate? = null
    private var isFollowHeadingEnabled = true
    private var hasSpokenStartNavigation = false

    // Smooth compass heading via Rotation Vector sensor
    private var sensorManager: SensorManager? = null
    private var rotationSensor: Sensor? = null
    private var compassBearing: Float = 0f
    private var hasCompassReading = false
    private var lastCompassUiUpdateMs = 0L
    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)
    private val compassSensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
            SensorManager.getOrientation(rotationMatrix, orientationAngles)
            val rawDegrees = ((Math.toDegrees(orientationAngles[0].toDouble()) + 360.0) % 360.0).toFloat()
            if (!hasCompassReading) {
                compassBearing = rawDegrees
                hasCompassReading = true
            } else {
                var delta = rawDegrees - compassBearing
                if (delta > 180f) delta -= 360f
                if (delta < -180f) delta += 360f
                compassBearing = (compassBearing + delta * 0.2f + 360f) % 360f
            }
            refreshPuckFromCompassIfStationary()
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    // Real GPS Tracking variables
    private var locationManager: LocationManager? = null
    private var locationListener: LocationListener? = null
    private var lastRealLocation: Location? = null
    private var latestNavigationLocation: Location? = null
    private var totalRealDistanceMeters = 0.0
    private val recordedPoints: MutableList<RoutePointDto> = mutableListOf()
    private val gpsTrackFilter = GpsTrackFilter()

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

        loadRunPreferences()
        initTextToSpeech()

        locationManager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        rotationSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

        if (com.example.runtrack.util.HudConfigManager.getKeepScreenOn(this)) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        shouldVibrate1Km = com.example.runtrack.util.HudConfigManager.getVibrateEvery1Km(this)
        vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
        configuredMetrics = com.example.runtrack.util.HudConfigManager.getSavedMetrics(this)

        applyWindowInsets()
        initActiveSessionOrParseExtras()
        initNavigationComponents()
        initViews()
        attachGoogleMap()
        updateLiveMetricsUi()
        startRunTimer()
    }

    private fun initNavigationComponents() {
        navEngine = if (guidePoints.size >= 2) {
            RouteNavigationEngine(guidePoints, routeName)
        } else {
            null
        }
        voiceGuidance = VoiceGuidanceManager(this, initialEnabled = true)
    }

    private fun initActiveSessionOrParseExtras() {
        if (intent.hasExtra(EXTRA_ROUTE_POINTS_JSON)) {
            val incomingPoints = parsePointsJson(intent.getStringExtra(EXTRA_ROUTE_POINTS_JSON))
            if (incomingPoints.isNotEmpty()) {
                ActiveRunManager.clearRun()
                isPaused = false
                isAutoPaused = false
                elapsedSeconds = 0
                totalRealDistanceMeters = 0.0
                recordedPoints.clear()
                lastRealLocation = null
                latestNavigationLocation = null
                gpsTrackFilter.reset()
                parseRouteExtras()
                ActiveRunManager.startNewRun(routeName, guidePoints)
                return
            }
        }

        if (ActiveRunManager.hasActiveRun()) {
            isPaused = ActiveRunManager.isPaused
            isAutoPaused = ActiveRunManager.isAutoPaused
            elapsedSeconds = ActiveRunManager.elapsedSeconds
            totalRealDistanceMeters = ActiveRunManager.totalRealDistanceMeters
            recordedPoints.clear()
            recordedPoints.addAll(ActiveRunManager.recordedPoints)
            routeName = ActiveRunManager.routeName
            guidePoints = ActiveRunManager.guidePoints
        } else {
            parseRouteExtras()
            ActiveRunManager.startNewRun(routeName, guidePoints)
        }
    }

    override fun onResume() {
        super.onResume()
        loadRunPreferences()
        setupHudSubCards()
        updateLiveMetricsUi()
        registerCompassSensor()
    }

    override fun onPause() {
        super.onPause()
        unregisterCompassSensor()
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterCompassSensor()
        stopLocationUpdates()
        timerJob?.cancel()

        voiceGuidance?.shutdown()
        voiceGuidance = null

        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
    }

    private fun registerCompassSensor() {
        val sensor = rotationSensor ?: return
        sensorManager?.registerListener(compassSensorListener, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    private fun unregisterCompassSensor() {
        sensorManager?.unregisterListener(compassSensorListener)
    }

    private fun loadRunPreferences() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        isAudioCuesEnabled = prefs.getBoolean("audio_cues_enabled", true)
        val intervalStr = prefs.getString("audio_cues_interval", "1.0") ?: "1.0"
        audioCueInterval = intervalStr.toDoubleOrNull() ?: 1.0

        gpsAccuracyMode = prefs.getString("gps_accuracy_mode", "BALANCED_STREET") ?: "BALANCED_STREET"
        gpsTrackFilter.updateAccuracyMode(gpsAccuracyMode)
        isAutoPauseEnabled = prefs.getBoolean("auto_pause_enabled", true)
        unitSystem = prefs.getString("unit_system", "METRIC") ?: "METRIC"
        isImperial = UnitUtils.isImperial(this)
    }

    private fun initTextToSpeech() {
        if (!isAudioCuesEnabled) return
        textToSpeech = TextToSpeech(applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = textToSpeech?.setLanguage(Locale("vi", "VN"))
                if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                    textToSpeech?.setLanguage(Locale.US)
                }
                isTtsReady = true
            }
        }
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
        guidePoints = parsePointsJson(intent.getStringExtra(EXTRA_ROUTE_POINTS_JSON))
    }

    private fun parsePointsJson(pointsJson: String?): List<RoutePointDto> {
        if (pointsJson.isNullOrBlank()) return emptyList()
        return try {
            val type = object : TypeToken<List<RoutePointDto>>() {}.type
            Gson().fromJson<List<RoutePointDto>>(pointsJson, type).orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun initViews() {
        tvDistanceValue = findViewById(R.id.tv_distance_value)
        tvDistanceUnitLabel = findViewById(R.id.tv_distance_label)

        tvBox1Label = findViewById(R.id.tv_box1_label)
        tvBox1Value = findViewById(R.id.tv_duration_value)
        tvBox1Sub = findViewById(R.id.tv_box1_sub)

        tvBox2Label = findViewById(R.id.tv_box2_label)
        tvBox2Value = findViewById(R.id.tv_pace_value)
        tvBox2Sub = findViewById(R.id.tv_box2_sub)

        tvBox3Label = findViewById(R.id.tv_box3_label)
        tvBox3Value = findViewById(R.id.tv_hr_value)
        tvBox3Sub = findViewById(R.id.tv_box3_sub)

        setupHudSubCards()

        findViewById<ImageView>(R.id.btn_back_tracking)?.setOnClickListener { finish() }
        val btnPause = findViewById<MaterialButton>(R.id.btn_pause_run)
        btnPause?.let { btn ->
            btn.text = if (isPaused) "TIẾP TỤC" else "TẠM DỪNG"
            btn.setOnClickListener { togglePause(btn) }
        }
        findViewById<MaterialCardView>(R.id.btn_hold_stop)?.let { btn ->
            btn.setOnClickListener { stopAndSaveRun(btn) }
        }
        setupMapControls()
    }

    private fun setupHudSubCards() {
        if (configuredMetrics.size < 3) return
        bindHudCardHeader(tvBox1Label, tvBox1Sub, configuredMetrics[0])
        bindHudCardHeader(tvBox2Label, tvBox2Sub, configuredMetrics[1])
        bindHudCardHeader(tvBox3Label, tvBox3Sub, configuredMetrics[2])
    }

    private fun bindHudCardHeader(tvLabel: TextView?, tvSub: TextView?, type: com.example.runtrack.util.HudMetricType) {
        tvLabel?.text = type.displayName.uppercase(Locale.US)
        tvLabel?.setCompoundDrawablesWithIntrinsicBounds(type.iconResId, 0, 0, 0)

        val customUnit = when (type) {
            com.example.runtrack.util.HudMetricType.PACE -> UnitUtils.getPaceUnit(this)
            com.example.runtrack.util.HudMetricType.SPEED -> UnitUtils.getSpeedUnit(this)
            else -> type.unitLabel
        }
        tvSub?.text = customUnit
    }

    private fun setupMapControls() {
        findViewById<View>(R.id.btn_map_zoom_in)?.setOnClickListener {
            googleMap?.animateCamera(CameraUpdateFactory.zoomIn())
        }
        findViewById<View>(R.id.btn_map_zoom_out)?.setOnClickListener {
            googleMap?.animateCamera(CameraUpdateFactory.zoomOut())
        }
        findViewById<View>(R.id.btn_map_location)?.setOnClickListener {
            enableFollowHeadingAndRecenter()
        }
        findViewById<View>(R.id.btn_toggle_voice_nav)?.setOnClickListener {
            val enabled = voiceGuidance?.toggle() ?: false
            refreshNavBannerUi()
            val msg = if (enabled) "Đã bật hướng dẫn giọng nói" else "Đã tắt hướng dẫn giọng nói"
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.btn_toggle_follow_heading)?.setOnClickListener {
            enableFollowHeadingAndRecenter()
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
        map.uiSettings.isCompassEnabled = true
        map.uiSettings.isRotateGesturesEnabled = true
        map.uiSettings.isTiltGesturesEnabled = true

        map.setOnCameraMoveStartedListener { reason ->
            if (reason == GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE && isFollowHeadingEnabled) {
                isFollowHeadingEnabled = false
                refreshNavBannerUi()
            }
        }

        if (guidePoints.size >= 2) {
            navOverlay.renderGuideRoute(map, guidePoints)
            findViewById<View>(R.id.card_nav_banner)?.visibility = View.VISIBLE
            val engine = navEngine
            if (engine != null) {
                lastNavUpdate = engine.initialBannerUpdate()
                refreshNavBannerUi()
                if (!hasSpokenStartNavigation) {
                    hasSpokenStartNavigation = true
                    voiceGuidance?.speakStartNavigation(routeName, engine.totalRouteMeters)
                }
            }
            GpsArtMapHelper.zoomToPoints(map, guidePoints.map { LatLng(it.lat, it.lng) }, 96)
        } else if (guidePoints.isNotEmpty()) {
            GpsArtMapHelper.zoomToPoints(map, guidePoints.map { LatLng(it.lat, it.lng) }, 96)
        }

        scheduleMapPaddingUpdate(map)

        livePolyline = map.addPolyline(
            PolylineOptions()
                .color(Color.parseColor("#22C55E"))
                .width(14f)
                .startCap(RoundCap())
                .endCap(RoundCap())
                .jointType(JointType.ROUND)
                .zIndex(4f)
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

    private fun scheduleMapPaddingUpdate(map: GoogleMap) {
        val root = findViewById<View>(R.id.root_layout_tracking) ?: return
        root.post {
            val navBanner = findViewById<View>(R.id.card_nav_banner)
            val topBar = findViewById<View>(R.id.layout_top_bar_tracking)
            val bottomDashboard = findViewById<View>(R.id.card_bottom_dashboard)
            val extraPadPx = (8 * resources.displayMetrics.density).roundToInt()

            val topAnchorBottom = if (navBanner != null && navBanner.visibility == View.VISIBLE && navBanner.bottom > 0) {
                navBanner.bottom
            } else {
                topBar?.bottom ?: 0
            }
            val topPadPx = maxOf(0, topAnchorBottom + extraPadPx)
            val bottomPadPx = bottomDashboard?.height ?: 0
            map.setPadding(0, topPadPx, 0, bottomPadPx)
        }
    }

    private fun refreshNavBannerUi() {
        val root = findViewById<View>(R.id.root_layout_tracking) ?: return
        val update = lastNavUpdate ?: return
        val voiceEnabled = voiceGuidance?.isEnabled ?: false
        navOverlay.bindNavigationBanner(root, update, voiceEnabled, isFollowHeadingEnabled)
    }

    private fun resolveActiveBearing(location: Location?, recommendedBearing: Float? = null): Float {
        if (location != null && location.hasBearing() && location.speed >= 1.2f) {
            return location.bearing
        }
        if (hasCompassReading) return compassBearing
        return recommendedBearing ?: 0f
    }

    private fun refreshPuckFromCompassIfStationary() {
        val map = googleMap ?: return
        val loc = latestNavigationLocation ?: lastRealLocation ?: return
        if (loc.hasSpeed() && loc.speed >= 1.2f) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastCompassUiUpdateMs < 150L) return
        lastCompassUiUpdateMs = now
        navOverlay.updateNavigationPuck(map, loc.latitude, loc.longitude, compassBearing)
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
            val lastGps = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            val lastNet = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            val initialLoc = lastGps ?: lastNet
            if (initialLoc != null && latestNavigationLocation == null) {
                latestNavigationLocation = initialLoc
                val bearing = resolveActiveBearing(initialLoc, lastNavUpdate?.recommendedBearing)
                googleMap?.let { map ->
                    navOverlay.updateNavigationPuck(map, initialLoc.latitude, initialLoc.longitude, bearing)
                    if (isFollowHeadingEnabled) {
                        navOverlay.animateNavigationCamera(map, initialLoc.latitude, initialLoc.longitude, bearing)
                    }
                }
            }

            locationListener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    onRealLocationReceived(location)
                }

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }

            val (gpsInterval, gpsMinDistance) = when (gpsAccuracyMode) {
                "HIGH_PRECISION_ART" -> Pair(1000L, 0.5f)
                "BATTERY_SAVER" -> Pair(5000L, 5.0f)
                else -> Pair(2000L, 2.0f)
            }

            val isBatterySaverTheme = com.example.runtrack.util.ThemeUtils.isBatterySaverEnabled(this)
            val finalGpsInterval = if (isBatterySaverTheme) maxOf(gpsInterval, 5000L) else gpsInterval
            val finalGpsMinDist = if (isBatterySaverTheme) maxOf(gpsMinDistance, 5.0f) else gpsMinDistance

            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    finalGpsInterval,
                    finalGpsMinDist,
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

    private fun onRealLocationReceived(location: Location) {
        if (location.provider == LocationManager.NETWORK_PROVIDER) {
            if (lastRealLocation == null && (!location.hasAccuracy() || location.accuracy <= 50.0f)) {
                latestNavigationLocation = location
                updateTurnByTurnNavigation(location)
            }
            return
        }

        val fix = GpsFix(
            lat = location.latitude,
            lng = location.longitude,
            accuracyMeters = if (location.hasAccuracy()) location.accuracy else 0f,
            timeMs = location.time,
            speedMps = if (location.hasSpeed()) location.speed else 0f,
            hasSpeed = location.hasSpeed(),
            provider = location.provider.orEmpty()
        )
        val result = gpsTrackFilter.evaluate(fix, isAutoPaused, commitRecordedPoint = false)
        if (!result.validForNavigation) {
            Log.d("TrackingActivity", "Bỏ qua GPS fix (${result.rejectReason}): acc=${fix.accuracyMeters}m")
            return
        }

        latestNavigationLocation = location
        updateTurnByTurnNavigation(location)

        if (isAutoPauseEnabled && !isPaused && !isStopping) {
            applyAutoPauseAction(result.autoPauseAction)
        }

        val canRecordPoint = !isPaused && !isStopping && (!isAutoPaused || recordedPoints.isEmpty())
        if (canRecordPoint && result.acceptedForTrack) {
            gpsTrackFilter.commitRecordedFix(fix)
            recordValidatedLocation(location, result.distanceDeltaMeters)
        }
    }

    private fun applyAutoPauseAction(action: AutoPauseAction) {
        when (action) {
            AutoPauseAction.PAUSE -> if (!isAutoPaused) {
                isAutoPaused = true
                ActiveRunManager.isAutoPaused = true
                Toast.makeText(this, "Tự động dừng (Vận tốc < 1.0 km/h)", Toast.LENGTH_SHORT).show()
            }
            AutoPauseAction.RESUME -> if (isAutoPaused) {
                isAutoPaused = false
                ActiveRunManager.isAutoPaused = false
                Toast.makeText(this, "Tự động tiếp tục...", Toast.LENGTH_SHORT).show()
            }
            AutoPauseAction.NONE -> Unit
        }
    }

    private fun recordValidatedLocation(location: Location, distanceDeltaMeters: Double) {
        if (recordedPoints.isNotEmpty()) {
            totalRealDistanceMeters += distanceDeltaMeters
        }
        recordedPoints.add(RoutePointDto(location.latitude, location.longitude))
        lastRealLocation = location

        ActiveRunManager.totalRealDistanceMeters = totalRealDistanceMeters
        ActiveRunManager.recordedPoints.clear()
        ActiveRunManager.recordedPoints.addAll(recordedPoints)

        syncLivePolyline()
        updateLiveMetricsUi()
    }

    private fun updateTurnByTurnNavigation(location: Location) {
        if (isStopping) return
        val gpsBearing = if (location.hasBearing() && location.speed >= 1.2f) location.bearing else null
        val speedMps = if (location.hasSpeed()) location.speed else 0f
        val update = navEngine?.updateLocation(location.latitude, location.longitude, gpsBearing, speedMps)

        val activeBearing = resolveActiveBearing(location, update?.recommendedBearing)
        googleMap?.let { map ->
            navOverlay.updateNavigationPuck(map, location.latitude, location.longitude, activeBearing)
            if (isFollowHeadingEnabled) {
                navOverlay.animateNavigationCamera(map, location.latitude, location.longitude, activeBearing)
            }
        }

        if (update != null) {
            lastNavUpdate = update
            refreshNavBannerUi()
            update.speechText?.let { speech ->
                voiceGuidance?.speak(speech, priority = update.isOffRoute || update.hasArrived)
            }
        }
    }

    private fun enableFollowHeadingAndRecenter() {
        isFollowHeadingEnabled = true
        refreshNavBannerUi()
        moveToCurrentRealLocation()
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
            latestNavigationLocation
                ?: lastRealLocation
                ?: lm?.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: lm?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        } catch (e: SecurityException) {
            latestNavigationLocation ?: lastRealLocation
        }

        if (currentLoc != null) {
            latestNavigationLocation = currentLoc
            val activeBearing = resolveActiveBearing(currentLoc, lastNavUpdate?.recommendedBearing)
            googleMap?.let { map ->
                navOverlay.updateNavigationPuck(map, currentLoc.latitude, currentLoc.longitude, activeBearing)
                navOverlay.animateNavigationCamera(map, currentLoc.latitude, currentLoc.longitude, activeBearing)
            }
        } else {
            Toast.makeText(this, "Đang định vị tín hiệu GPS...", Toast.LENGTH_SHORT).show()
        }
    }

    private fun togglePause(btnPause: MaterialButton) {
        isPaused = !isPaused
        ActiveRunManager.isPaused = isPaused
        ActiveRunManager.isAutoPaused = false

        if (isPaused) {
            btnPause.text = "TIẾP TỤC"
            Toast.makeText(this, "Tạm dừng buổi chạy", Toast.LENGTH_SHORT).show()
        } else {
            btnPause.text = "TẠM DỪNG"
            isAutoPaused = false
            Toast.makeText(this, "Tiếp tục chạy...", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startRunTimer() {
        timerJob?.cancel()
        timerJob = lifecycleScope.launch {
            while (isActive) {
                delay(1000L)
                if (!isPaused && !isAutoPaused && !isStopping) {
                    elapsedSeconds += 1
                    ActiveRunManager.elapsedSeconds = elapsedSeconds
                    updateLiveMetricsUi()
                }
            }
        }
    }

    private fun syncLivePolyline() {
        livePolyline?.points = recordedPoints.map { LatLng(it.lat, it.lng) }
    }

    private fun updateLiveMetricsUi() {
        val distanceKm = totalRealDistanceMeters / 1000.0
        val displayDistance = UnitUtils.convertDistance(this, distanceKm)
        val unitLabelStr = UnitUtils.getDistanceUnit(this, uppercase = true)

        tvDistanceValue?.text = UnitUtils.formatDistanceValue(this, distanceKm)
        tvDistanceUnitLabel?.text = "KHOẢNG CÁCH ($unitLabelStr)"

        val unitInt = displayDistance.toInt()
        if (shouldVibrate1Km && unitInt > lastVibratedKmInt && unitInt > 0) {
            lastVibratedKmInt = unitInt
            trigger1KmVibration()
        }

        checkAndTriggerVoiceCue(displayDistance)

        if (configuredMetrics.size >= 3) {
            updateHudBoxValue(tvBox1Value, configuredMetrics[0], distanceKm, elapsedSeconds)
            updateHudBoxValue(tvBox2Value, configuredMetrics[1], distanceKm, elapsedSeconds)
            updateHudBoxValue(tvBox3Value, configuredMetrics[2], distanceKm, elapsedSeconds)
        }
    }

    private fun checkAndTriggerVoiceCue(displayDistance: Double) {
        if (!isAudioCuesEnabled || !isTtsReady || audioCueInterval <= 0) return
        val currentLapIndex = (displayDistance / audioCueInterval).toInt()

        if (currentLapIndex > lastSpeechLapIndex && currentLapIndex > 0) {
            lastSpeechLapIndex = currentLapIndex
            val announcedDist = currentLapIndex * audioCueInterval
            val avgPaceSec = if (displayDistance > 0.01) (elapsedSeconds / displayDistance).roundToInt() else 0
            val pMins = avgPaceSec / 60
            val pSecs = avgPaceSec % 60

            val unitName = UnitUtils.getDistanceUnit(this)
            val speechMsg = "Quãng đường ${String.format(Locale.US, "%.1f", announcedDist)} $unitName. Vận tốc trung bình $pMins phút $pSecs giây mỗi $unitName."

            try {
                textToSpeech?.speak(speechMsg, TextToSpeech.QUEUE_FLUSH, null, "audio_cue_$currentLapIndex")
            } catch (e: Exception) {
                Log.e("TrackingActivity", "Lỗi phát TextToSpeech: ${e.message}")
            }
        }
    }

    private fun trigger1KmVibration() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                vibrator?.vibrate(android.os.VibrationEffect.createOneShot(500L, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(500L)
            }
        } catch (_: Exception) {}
    }

    private fun updateHudBoxValue(
        tvVal: TextView?,
        type: com.example.runtrack.util.HudMetricType,
        distanceKm: Double,
        elapsedSec: Int
    ) {
        if (tvVal == null) return
        when (type) {
            com.example.runtrack.util.HudMetricType.DURATION -> {
                val mins = elapsedSec / 60
                val secs = elapsedSec % 60
                tvVal.text = String.format(Locale.US, "%02d:%02d", mins, secs)
            }
            com.example.runtrack.util.HudMetricType.PACE -> {
                if (distanceKm > 0.01 && elapsedSec > 0) {
                    val paceSecPerKm = (elapsedSec / distanceKm).roundToInt()
                    tvVal.text = UnitUtils.formatPaceValue(this, paceSecPerKm)
                } else {
                    tvVal.text = "--'--\""
                }
            }
            com.example.runtrack.util.HudMetricType.SPEED -> {
                val speedKmh = if (elapsedSec > 0) distanceKm / (elapsedSec / 3600.0) else 0.0
                tvVal.text = UnitUtils.formatSpeedValue(this, speedKmh)
            }
            com.example.runtrack.util.HudMetricType.CALORIES -> {
                val cal = (distanceKm * 65.0).roundToInt()
                tvVal.text = cal.toString()
            }
            com.example.runtrack.util.HudMetricType.HEART_RATE -> {
                val hr = if (elapsedSec > 0) 145 + (elapsedSec % 10) - 5 else 145
                tvVal.text = hr.toString()
            }
        }
    }

    private fun stopAndSaveRun(btnStop: MaterialCardView) {
        if (isStopping) return
        isStopping = true
        isPaused = true
        timerJob?.cancel()
        stopLocationUpdates()
        btnStop.isEnabled = false
        ActiveRunManager.clearRun()

        val durationSeconds = maxOf(1, elapsedSeconds)
        val distanceKm = (totalRealDistanceMeters / 1000.0 * 100.0).roundToInt() / 100.0
        val syncDistanceKm = LocalActivityStore.resolveSyncDistanceKm(distanceKm)
        val avgPaceSeconds = if (distanceKm > 0.01) (durationSeconds / distanceKm).roundToInt() else 0
        val caloriesBurned = maxOf(1, (distanceKm * 65.0).roundToInt())
        val runTitle = routeName?.takeIf { it.isNotBlank() }?.let { "GPS Art: $it" } ?: "Buổi chạy RunTrack"
        val pointsPayload = collectRecordedRoutePoints()

        val request = ActivityCreateRequest(
            title = runTitle,
            distance_km = syncDistanceKm,
            duration_seconds = durationSeconds,
            avg_pace_seconds = avgPaceSeconds,
            calories_burned = caloriesBurned,
            route_points = pointsPayload
        )

        lifecycleScope.launch {
            val createdItem = saveActivityToServer(request)
            val saved = createdItem != null
            val baseItem = createdItem ?: buildLocalActivityItem(
                runTitle, syncDistanceKm, durationSeconds, avgPaceSeconds, caloriesBurned, pointsPayload
            )
            val finalItem = if (baseItem.route_points.isNullOrEmpty()) {
                baseItem.copy(route_points = pointsPayload)
            } else {
                baseItem
            }
            if (!saved) {
                LocalActivityStore.savePending(this@TrackingActivity, request, finalItem)
            }
            val toastMsg = if (saved) "Đã lưu buổi chạy lên máy chủ!" else "Ngoại tuyến: đã lưu buổi chạy cục bộ."
            Toast.makeText(this@TrackingActivity, toastMsg, Toast.LENGTH_SHORT).show()
            openRunSummary(finalItem, saved)
        }
    }

    private fun collectRecordedRoutePoints(): List<RoutePointDto> {
        return recordedPoints.ifEmpty {
            (lastRealLocation ?: latestNavigationLocation)?.let {
                listOf(RoutePointDto(it.latitude, it.longitude))
            } ?: emptyList()
        }
    }

    private fun buildLocalActivityItem(
        runTitle: String,
        distanceKm: Double,
        durationSeconds: Int,
        avgPaceSeconds: Int,
        caloriesBurned: Int,
        pointsPayload: List<RoutePointDto>
    ): com.example.runtrack.network.model.dashboard.ActivityItem {
        val nowIso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(java.util.Date())
        return com.example.runtrack.network.model.dashboard.ActivityItem(
            id = "local_${System.currentTimeMillis()}",
            title = runTitle,
            activity_type = "Ngoài trời",
            distance_km = distanceKm.toFloat(),
            duration_seconds = durationSeconds,
            avg_pace_seconds = avgPaceSeconds,
            calories_burned = caloriesBurned,
            avg_heart_rate = 145,
            start_time = nowIso,
            created_at = nowIso,
            route_points = pointsPayload
        )
    }

    private suspend fun saveActivityToServer(request: ActivityCreateRequest): com.example.runtrack.network.model.dashboard.ActivityItem? {
        return try {
            val response = withContext(Dispatchers.IO) {
                ApiClient.getAuthenticatedService(this@TrackingActivity).createActivity(request)
            }
            if (response.isSuccessful) {
                response.body()
            } else {
                Log.e(
                    "TrackingActivity",
                    "POST /activities failed: HTTP ${response.code()} ${response.errorBody()?.string()}"
                )
                null
            }
        } catch (e: Exception) {
            Log.e("TrackingActivity", "POST /activities error: ${e.message}", e)
            null
        }
    }

    private fun openRunSummary(item: com.example.runtrack.network.model.dashboard.ActivityItem, saved: Boolean) {
        val intent = Intent(this, RunSummaryActivity::class.java).apply {
            putExtra(RunSummaryActivity.EXTRA_ACTIVITY_JSON, Gson().toJson(item))
            putExtra(RunSummaryActivity.EXTRA_DISTANCE_KM, item.distance_km.toDouble())
            putExtra(RunSummaryActivity.EXTRA_DURATION_SECONDS, item.duration_seconds)
            putExtra(RunSummaryActivity.EXTRA_ACTIVITY_SAVED, saved)
            putExtra(RunSummaryActivity.EXTRA_ROUTE_POINTS_JSON, Gson().toJson(item.route_points))
        }
        startActivity(intent)
        finish()
    }
}
