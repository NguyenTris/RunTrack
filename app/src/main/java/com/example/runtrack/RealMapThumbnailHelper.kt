package com.example.runtrack

import android.content.Context
import android.graphics.Color
import com.example.runtrack.network.model.dashboard.RoutePointDto
import com.example.runtrack.util.DeviceLocationHelper
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.PolylineOptions
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicLong

object RealMapThumbnailHelper {

    val DEFAULT_FALLBACK_LATLNG: LatLng = LatLng(10.7769, 106.7009)

    private val initializedMaps: MutableSet<MapView> =
        Collections.newSetFromMap(WeakHashMap())
    private val renderTokens: MutableMap<MapView, Long> = WeakHashMap()
    private val tokenCounter = AtomicLong(0L)

    fun initLiteMapView(mapView: MapView) {
        if (initializedMaps.add(mapView)) {
            runCatching {
                mapView.onCreate(null)
                mapView.onResume()
            }
        }
    }

    fun resolveFallbackLatLng(context: Context): LatLng {
        val lastKnown = DeviceLocationHelper.getBestLastKnownLocation(context)
        return if (lastKnown != null) {
            LatLng(lastKnown.latitude, lastKnown.longitude)
        } else {
            DEFAULT_FALLBACK_LATLNG
        }
    }

    fun renderLiteMap(
        mapView: MapView,
        points: List<RoutePointDto>?,
        strokeColor: Int,
        fallbackLatLng: LatLng = DEFAULT_FALLBACK_LATLNG,
        paddingPx: Int = 24,
        onMapClick: (() -> Unit)? = null
    ) {
        initLiteMapView(mapView)
        val token = tokenCounter.incrementAndGet()
        renderTokens[mapView] = token

        mapView.getMapAsync { map ->
            if (renderTokens[mapView] != token) return@getMapAsync
            configureLiteMap(map, onMapClick)
            drawPointsOrFallback(map, points, strokeColor, fallbackLatLng, paddingPx)
        }
    }

    fun clearLiteMap(mapView: MapView) {
        renderTokens.remove(mapView)
        if (!initializedMaps.contains(mapView)) return
        mapView.getMapAsync { map ->
            if (renderTokens[mapView] == null) {
                map.clear()
                map.setOnMapClickListener(null)
                map.mapType = GoogleMap.MAP_TYPE_NONE
            }
        }
    }

    private fun configureLiteMap(map: GoogleMap, onMapClick: (() -> Unit)?) {
        map.uiSettings.apply {
            isMapToolbarEnabled = false
            isCompassEnabled = false
            setAllGesturesEnabled(false)
        }
        map.mapType = GoogleMap.MAP_TYPE_NORMAL
        map.clear()
        if (onMapClick != null) {
            map.setOnMapClickListener { onMapClick() }
        } else {
            map.setOnMapClickListener(null)
        }
    }

    private fun drawPointsOrFallback(
        map: GoogleMap,
        points: List<RoutePointDto>?,
        strokeColor: Int,
        fallbackLatLng: LatLng,
        paddingPx: Int
    ) {
        if (points.isNullOrEmpty()) {
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(fallbackLatLng, 14.5f))
            return
        }
        val latLngs = points.map { LatLng(it.lat, it.lng) }
        if (latLngs.size == 1) {
            val single = latLngs.first()
            map.addMarker(
                MarkerOptions()
                    .position(single)
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_CYAN))
            )
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(single, 15.5f))
            return
        }
        drawMultiPointRoute(map, latLngs, strokeColor, paddingPx)
    }

    private fun drawMultiPointRoute(
        map: GoogleMap,
        latLngs: List<LatLng>,
        strokeColor: Int,
        paddingPx: Int
    ) {
        val glowColor = Color.argb(
            76,
            Color.red(strokeColor),
            Color.green(strokeColor),
            Color.blue(strokeColor)
        )
        map.addPolyline(
            PolylineOptions()
                .addAll(latLngs)
                .color(glowColor)
                .width(12f)
                .geodesic(true)
        )
        map.addPolyline(
            PolylineOptions()
                .addAll(latLngs)
                .color(strokeColor)
                .width(6f)
                .geodesic(true)
        )
        map.addMarker(
            MarkerOptions()
                .position(latLngs.first())
                .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_CYAN))
        )
        map.addMarker(
            MarkerOptions()
                .position(latLngs.last())
                .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_RED))
        )
        moveCameraToBounds(map, latLngs, paddingPx)
    }

    private fun moveCameraToBounds(map: GoogleMap, latLngs: List<LatLng>, paddingPx: Int) {
        val builder = LatLngBounds.Builder().apply {
            latLngs.forEach { include(it) }
        }
        try {
            map.moveCamera(CameraUpdateFactory.newLatLngBounds(builder.build(), paddingPx))
        } catch (_: Exception) {
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(latLngs.first(), 15f))
        }
    }
}
