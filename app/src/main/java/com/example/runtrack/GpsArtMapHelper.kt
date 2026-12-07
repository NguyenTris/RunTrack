package com.example.runtrack

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.widget.TextView
import com.example.runtrack.network.model.community.GpsArtRouteDto
import com.example.runtrack.util.DeviceLocationHelper
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.PolylineOptions
import java.util.Locale
import kotlin.math.roundToInt

object GpsArtMapHelper {

    const val NEON_GREEN: Int = 0xFF39FF14.toInt()

    fun resolveIconRes(iconKey: String): Int {
        return when (iconKey.lowercase()) {
            "dinosaur", "trex", "dino" -> R.drawable.ic_dinosaur
            "heart" -> R.drawable.ic_heart
            "bolt", "thunder", "lightning" -> R.drawable.ic_thunderbolt
            else -> R.drawable.ic_target
        }
    }

    fun toSuggestion(route: GpsArtRouteDto): ArtSuggestion {
        return ArtSuggestion(
            id = route.id,
            name = route.name,
            distance = String.format(Locale.US, "%.2f KM", route.distance_km),
            iconResId = resolveIconRes(route.icon_key)
        )
    }

    fun toHotRoute(route: GpsArtRouteDto): HotRoute {
        val area = route.city.ifBlank { "Gần vị trí của bạn" }
        val tag = when (route.icon_key.lowercase()) {
            "bolt" -> "WARM UP"
            "heart" -> "5K ROAD"
            "dinosaur", "dino" -> "LONG RUN"
            else -> "GPS ROUTE"
        }
        return HotRoute(
            id = route.id,
            title = route.name,
            subtitle = "$area • Bám đường thật",
            distance = String.format(Locale.US, "%.1f KM", route.distance_km),
            badgeTag = tag,
            runsCount = formatEtaRange(route.distance_km),
            imageResId = R.drawable.ic_map_placeholder
        )
    }

    fun formatEtaRange(distanceKm: Double): String {
        if (distanceKm <= 0.0) return "-- PHÚT"
        val minMinutes = (distanceKm * 5.5).roundToInt().coerceAtLeast(1)
        val maxMinutes = (distanceKm * 6.5).roundToInt().coerceAtLeast(minMinutes + 1)
        return "$minMinutes-$maxMinutes PHÚT"
    }

    fun formatTurnsSubtitle(pointCount: Int): String {
        if (pointCount <= 1) return "Đang tính đường phố thật"
        val segmentCount = maxOf(4, pointCount / 8)
        return "$segmentCount đoạn bám đường thật"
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

        map.addPolyline(
            PolylineOptions()
                .addAll(latLngs)
                .color(NEON_GREEN)
                .width(10f)
                .geodesic(true)
        )
        map.addMarker(MarkerOptions().position(latLngs.first()).title("Xuất phát • ${route.name}"))
        zoomToPoints(map, latLngs)
    }

    fun bindRouteMetrics(root: View, route: GpsArtRouteDto, areaLabel: String) {
        root.findViewById<TextView>(R.id.tv_map_route_badge)?.text = route.name.uppercase(Locale.getDefault())
        root.findViewById<TextView>(R.id.tv_map_location_badge)?.text = areaLabel
        root.findViewById<TextView>(R.id.tv_route_distance_value)?.text =
            String.format(Locale.US, "%.2f KM", route.distance_km)
        root.findViewById<TextView>(R.id.tv_route_turns_sub)?.text =
            formatTurnsSubtitle(route.points.size)
        root.findViewById<TextView>(R.id.tv_route_accuracy_value)?.text = "OSRM ROAD"
        root.findViewById<TextView>(R.id.tv_route_eta_value)?.text =
            formatEtaRange(route.distance_km)
    }

    fun zoomToPoints(map: GoogleMap, points: List<LatLng>, paddingPx: Int = 64) {
        if (points.isEmpty()) return
        if (points.size == 1) {
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(points.first(), 15f))
            return
        }
        val builder = LatLngBounds.Builder()
        points.forEach { builder.include(it) }
        try {
            map.animateCamera(CameraUpdateFactory.newLatLngBounds(builder.build(), paddingPx))
        } catch (_: Exception) {
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(points.first(), 14.5f))
        }
    }

    fun fallbackRoutes(): List<GpsArtRouteDto> = emptyList()
}
