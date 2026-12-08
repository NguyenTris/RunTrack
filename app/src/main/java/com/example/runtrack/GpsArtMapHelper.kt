package com.example.runtrack

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.widget.TextView
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.model.community.GpsArtRouteDto
import com.example.runtrack.network.model.dashboard.RoutePointDto
import com.example.runtrack.util.ActiveRunManager
import com.example.runtrack.util.DeviceLocationHelper
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.PolylineOptions
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object GpsArtMapHelper {

    const val NEON_GREEN: Int = 0xFF39FF14.toInt()
    const val NEON_CYAN: Int = 0xFF00F0FF.toInt()

    fun resolveIconRes(iconKey: String): Int = when (iconKey.lowercase()) {
        "dinosaur", "trex", "dino" -> R.drawable.ic_dinosaur
        "heart" -> R.drawable.ic_heart
        "bolt", "thunder", "lightning" -> R.drawable.ic_thunderbolt
        else -> R.drawable.ic_target
    }

    fun toSuggestion(route: GpsArtRouteDto): ArtSuggestion = ArtSuggestion(
        id = route.id,
        name = route.name,
        distance = String.format(Locale.US, "%.2f KM", route.distance_km),
        iconResId = resolveIconRes(route.icon_key)
    )

    fun drawMiniRouteBitmap(points: List<RoutePointDto>?): Bitmap? {
        if (points.isNullOrEmpty() || points.size < 2) return null
        return try {
            val width = 320
            val height = 200
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.parseColor("#1E293B"))

            var minLat = Double.MAX_VALUE
            var maxLat = -Double.MAX_VALUE
            var minLng = Double.MAX_VALUE
            var maxLng = -Double.MAX_VALUE

            for (pt in points) {
                if (pt.lat < minLat) minLat = pt.lat
                if (pt.lat > maxLat) maxLat = pt.lat
                if (pt.lng < minLng) minLng = pt.lng
                if (pt.lng > maxLng) maxLng = pt.lng
            }

            val latDiff = if (maxLat - minLat == 0.0) 0.0001 else maxLat - minLat
            val lngDiff = if (maxLng - minLng == 0.0) 0.0001 else maxLng - minLng

            val paint = Paint().apply {
                color = Color.parseColor("#39FF14")
                strokeWidth = 8f
                style = Paint.Style.STROKE
                isAntiAlias = true
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }

            val padding = 35f
            val drawW = width - 2 * padding
            val drawH = height - 2 * padding

            val path = Path()
            for ((index, pt) in points.withIndex()) {
                val x = (padding + ((pt.lng - minLng) / lngDiff) * drawW).toFloat()
                val y = (height - padding - ((pt.lat - minLat) / latDiff) * drawH).toFloat()
                if (index == 0) {
                    path.moveTo(x, y)
                } else {
                    path.lineTo(x, y)
                }
            }
            canvas.drawPath(path, paint)
            bitmap
        } catch (_: Exception) {
            null
        }
    }

    fun toHotRoute(route: GpsArtRouteDto): HotRoute {
        val area = route.city.ifBlank { "Gần vị trí của bạn" }
        val tag = when (route.icon_key.lowercase()) {
            "bolt" -> "WARM UP"
            "heart" -> "5KM ROAD"
            "dinosaur", "dino" -> "LONG RUN"
            else -> "GPS ROUTE"
        }
        val bitmap = drawMiniRouteBitmap(route.points)
        return HotRoute(
            id = route.id,
            title = route.name,
            subtitle = "$area • Bám đường thật",
            distance = String.format(Locale.US, "%.1f KM", route.distance_km),
            badgeTag = tag,
            runsCount = formatEtaRange(route.distance_km),
            imageResId = R.drawable.ic_map_placeholder,
            points = route.points,
            routeBitmap = bitmap,
            city = area,
            distanceKm = route.distance_km,
            iconKey = route.icon_key
        )
    }

    fun buildHotRouteDetailIntent(
        context: Context,
        route: HotRoute,
        fallbackLat: Double?,
        fallbackLon: Double?,
        gson: Gson
    ): Intent = Intent(context, GpsArtActivity::class.java).apply {
        putExtra(GpsArtActivity.EXTRA_SELECTED_ROUTE_ID, route.id)
        val pts = route.points
        if (pts != null && pts.size >= 2) {
            val dto = GpsArtRouteDto(
                id = route.id,
                name = route.title,
                distance_km = route.distanceKm,
                city = route.city,
                icon_key = route.iconKey,
                points = pts
            )
            putExtra(GpsArtActivity.EXTRA_PRELOADED_ROUTE_JSON, gson.toJson(dto))
            putExtra(GpsArtActivity.EXTRA_LAT, pts.first().lat)
            putExtra(GpsArtActivity.EXTRA_LON, pts.first().lng)
        } else {
            fallbackLat?.let { putExtra(GpsArtActivity.EXTRA_LAT, it) }
            fallbackLon?.let { putExtra(GpsArtActivity.EXTRA_LON, it) }
        }
    }

    fun formatEtaRange(distanceKm: Double): String {
        if (distanceKm <= 0.0) return "-- PHÚT"
        val minMinutes = (distanceKm * 5.5).roundToInt().coerceAtLeast(1)
        val maxMinutes = (distanceKm * 6.5).roundToInt().coerceAtLeast(minMinutes + 1)
        return "$minMinutes-$maxMinutes PHÚT"
    }

    fun formatTurnsSubtitle(pointCount: Int): String {
        if (pointCount <= 1) return "Đang tính đường phố thật"
        return "${maxOf(4, pointCount / 8)} đoạn bám đường thật"
    }

    @SuppressLint("MissingPermission")
    fun enableMyLocationAndFocus(context: Context, map: GoogleMap, lat: Double?, lon: Double?) {
        if (DeviceLocationHelper.hasLocationPermission(context)) {
            runCatching { map.isMyLocationEnabled = true }
            map.uiSettings.isMyLocationButtonEnabled = false
        }
        if (lat != null && lon != null) {
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), 15.5f))
        }
    }

    fun drawRouteOnMap(map: GoogleMap, route: GpsArtRouteDto) {
        map.clear()
        val latLngs = route.points.map { LatLng(it.lat, it.lng) }
        if (latLngs.isEmpty()) return
        map.addPolyline(PolylineOptions().addAll(latLngs).color(NEON_GREEN).width(10f).geodesic(true))
        map.addMarker(MarkerOptions().position(latLngs.first()).title("Xuất phát • ${route.name}"))
        zoomToPoints(map, latLngs)
    }

    fun drawCustomPath(map: GoogleMap, points: List<RoutePointDto>, isSnapped: Boolean, label: String) {
        map.clear()
        val latLngs = points.map { LatLng(it.lat, it.lng) }
        if (latLngs.isEmpty()) return
        if (latLngs.size == 1) {
            map.addMarker(MarkerOptions().position(latLngs.first()).title("Điểm xuất phát — chạm/vẽ tiếp"))
            return
        }
        map.addPolyline(
            PolylineOptions().addAll(latLngs).color(if (isSnapped) NEON_GREEN else NEON_CYAN).width(10f).geodesic(true)
        )
        val isClosed = GpsArtDrawingState.haversineKm(
            latLngs.first().latitude, latLngs.first().longitude, latLngs.last().latitude, latLngs.last().longitude
        ) <= 0.015
        map.addMarker(MarkerOptions().position(latLngs.first()).title("Đầu • $label"))
        if (!isClosed) map.addMarker(MarkerOptions().position(latLngs.last()).title("Cuối • $label"))
    }

    fun bindRouteMetrics(root: View, route: GpsArtRouteDto, areaLabel: String, isSnapped: Boolean = true) {
        root.findViewById<TextView>(R.id.tv_map_route_badge)?.text = route.name.uppercase(Locale.getDefault())
        root.findViewById<TextView>(R.id.tv_map_location_badge)?.text = areaLabel
        root.findViewById<TextView>(R.id.tv_route_distance_value)?.text = String.format(Locale.US, "%.2f KM", route.distance_km)
        root.findViewById<TextView>(R.id.tv_route_turns_sub)?.text =
            if (isSnapped) formatTurnsSubtitle(route.points.size) else "${route.points.size} điểm vẽ tay"
        root.findViewById<TextView>(R.id.tv_route_accuracy_value)?.text = if (isSnapped) "OSRM ROAD" else "VẼ TỰ DO"
        root.findViewById<TextView>(R.id.tv_route_eta_value)?.text = formatEtaRange(route.distance_km)
    }

    fun zoomToPoints(map: GoogleMap, points: List<LatLng>, paddingPx: Int = 64) {
        if (points.isEmpty()) return
        if (points.size == 1) { map.moveCamera(CameraUpdateFactory.newLatLngZoom(points.first(), 15f)); return }
        val builder = LatLngBounds.Builder().apply { points.forEach { include(it) } }
        try {
            map.animateCamera(CameraUpdateFactory.newLatLngBounds(builder.build(), paddingPx))
        } catch (_: Exception) {
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(points.first(), 14.5f))
        }
    }

    fun fallbackRoutes(): List<GpsArtRouteDto> = emptyList()

    suspend fun fetchAreaAndRoutes(
        context: Context,
        lat: Double,
        lon: Double,
        routeMode: String = GpsArtRouteOptimizer.MODE_SHORTEST,
        targetDistanceKm: Double? = null
    ): Pair<String, List<GpsArtRouteDto>> {
        val area = withContext(Dispatchers.IO) { DeviceLocationHelper.resolveAreaLabel(context, lat, lon) }
        val normalizedMode = if (routeMode == GpsArtRouteOptimizer.MODE_LOW_TRAFFIC) {
            GpsArtRouteOptimizer.MODE_LOW_TRAFFIC
        } else {
            GpsArtRouteOptimizer.MODE_SHORTEST
        }
        val validTarget = targetDistanceKm?.takeIf { GpsArtRouteOptimizer.isValidTargetDistanceKm(it) }
        val serverRoutes = withContext(Dispatchers.IO) {
            runCatching {
                ApiClient.instance.getGpsArtRoutes(
                    lat = lat,
                    lon = lon,
                    city = area,
                    routeMode = normalizedMode,
                    targetDistanceKm = validTarget
                )
            }.getOrNull()?.takeIf { it.isSuccessful }?.body().orEmpty()
        }
        val loaded = if (validTarget != null && serverRoutes.none { it.id == "100" }) {
            val directTarget = withContext(Dispatchers.IO) {
                OsrmDirectSuggestClient.suggestTargetLoopRoute(lat, lon, area, validTarget, normalizedMode)
            }
            if (directTarget != null) listOf(directTarget) + serverRoutes else serverRoutes
        } else {
            serverRoutes
        }
        val saved = SavedGpsRouteStore.getSavedRoutes(context)
        val merged = if (loaded.isNotEmpty()) {
            GpsArtRouteEditorHelper.mergeSavedAndLoaded(loaded, saved)
        } else {
            saved
        }
        return area to merged
    }

    fun configureMapGestures(map: GoogleMap, enabled: Boolean) {
        map.uiSettings.apply {
            isZoomControlsEnabled = false
            isZoomGesturesEnabled = enabled
            isScrollGesturesEnabled = enabled
            isScrollGesturesEnabledDuringRotateOrZoom = enabled
            isRotateGesturesEnabled = enabled
            isTiltGesturesEnabled = false
        }
    }

    fun applyMapTransform(map: GoogleMap, zoomDelta: Float, scrollDx: Float, scrollDy: Float) {
        if (abs(scrollDx) > 0.5f || abs(scrollDy) > 0.5f) {
            map.moveCamera(CameraUpdateFactory.scrollBy(scrollDx, scrollDy))
        }
        if (abs(zoomDelta) > 0.005f) {
            map.moveCamera(CameraUpdateFactory.zoomBy(zoomDelta))
        }
    }

    fun buildTrackingIntent(context: Context, route: GpsArtRouteDto?, gson: Gson): Intent =
        Intent(context, TrackingActivity::class.java).apply {
            route?.let {
                putExtra(TrackingActivity.EXTRA_ROUTE_NAME, it.name)
                putExtra(TrackingActivity.EXTRA_ROUTE_POINTS_JSON, gson.toJson(it.points))
            }
        }

    fun setupBottomNavigation(context: Context, bottomNav: BottomNavigationView?, finishOnHome: Boolean) {
        bottomNav ?: return
        bottomNav.selectedItemId = R.id.nav_tracking
        bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_activity -> {
                    context.startActivity(Intent(context, DashboardActivity::class.java))
                    if (finishOnHome) (context as? Activity)?.finish()
                    true
                }
                R.id.nav_tracking -> {
                    ActiveRunManager.handleTrackingTabClick(context) { bottomNav.selectedItemId = R.id.nav_activity }
                    true
                }
                R.id.nav_leaderboard -> { context.startActivity(Intent(context, LeaderboardActivity::class.java)); true }
                R.id.nav_profile -> { context.startActivity(Intent(context, ProfileActivity::class.java)); true }
                else -> false
            }
        }
    }
}
