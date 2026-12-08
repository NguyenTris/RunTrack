package com.example.runtrack.navigation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.widget.TextView
import com.example.runtrack.R
import com.example.runtrack.network.model.dashboard.RoutePointDto
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.JointType
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.Polyline
import com.google.android.gms.maps.model.PolylineOptions
import com.google.android.gms.maps.model.RoundCap
import com.google.android.material.card.MaterialCardView

class TrackingNavigationOverlayHelper {

    private var guideOuterLine: Polyline? = null
    private var guideInnerLine: Polyline? = null
    private var startMarker: Marker? = null
    private var endMarker: Marker? = null
    private var navPuckMarker: Marker? = null
    private var cachedPuckDescriptor: BitmapDescriptor? = null

    fun renderGuideRoute(map: GoogleMap, guidePoints: List<RoutePointDto>) {
        clearGuideRoute()
        if (guidePoints.size < 2) return

        val latLngs = guidePoints.map { LatLng(it.lat, it.lng) }
        guideOuterLine = map.addPolyline(
            PolylineOptions()
                .addAll(latLngs)
                .color(Color.parseColor(COLOR_ROUTE_OUTLINE))
                .width(20f)
                .startCap(RoundCap())
                .endCap(RoundCap())
                .jointType(JointType.ROUND)
                .zIndex(1f)
        )
        guideInnerLine = map.addPolyline(
            PolylineOptions()
                .addAll(latLngs)
                .color(Color.parseColor(COLOR_ROUTE_CORE))
                .width(13f)
                .startCap(RoundCap())
                .endCap(RoundCap())
                .jointType(JointType.ROUND)
                .zIndex(2f)
        )
        startMarker = map.addMarker(
            MarkerOptions()
                .position(latLngs.first())
                .title("Xuất phát")
                .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN))
                .zIndex(3f)
        )
        endMarker = map.addMarker(
            MarkerOptions()
                .position(latLngs.last())
                .title("Đích")
                .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_ORANGE))
                .zIndex(3f)
        )
    }

    fun updateNavigationPuck(map: GoogleMap, lat: Double, lon: Double, bearing: Float) {
        val pos = LatLng(lat, lon)
        val icon = cachedPuckDescriptor ?: createNavigationChevronBitmap().also {
            cachedPuckDescriptor = it
        }
        val existing = navPuckMarker
        if (existing == null) {
            navPuckMarker = map.addMarker(
                MarkerOptions()
                    .position(pos)
                    .icon(icon)
                    .flat(true)
                    .anchor(0.5f, 0.5f)
                    .rotation(bearing)
                    .zIndex(10f)
            )
        } else {
            existing.position = pos
            existing.rotation = bearing
        }
    }

    fun animateNavigationCamera(
        map: GoogleMap,
        lat: Double,
        lon: Double,
        bearing: Float,
        zoom: Float = 17.6f,
        tilt: Float = 48f
    ) {
        val pos = CameraPosition.Builder()
            .target(LatLng(lat, lon))
            .bearing(bearing)
            .tilt(tilt)
            .zoom(zoom)
            .build()
        map.animateCamera(CameraUpdateFactory.newCameraPosition(pos), CAMERA_ANIM_MS, null)
    }

    fun bindNavigationBanner(
        root: View,
        update: NavigationUpdate,
        voiceEnabled: Boolean,
        followHeading: Boolean
    ) {
        val card = root.findViewById<MaterialCardView>(R.id.card_nav_banner)
        val tvArrow = root.findViewById<TextView>(R.id.tv_nav_arrow)
        val tvInstruction = root.findViewById<TextView>(R.id.tv_nav_instruction)
        val tvDistance = root.findViewById<TextView>(R.id.tv_nav_distance)
        val voiceView = root.findViewById<View>(R.id.btn_toggle_voice_nav)
        val headingView = root.findViewById<View>(R.id.btn_toggle_follow_heading)

        val bgHex = if (update.isOffRoute) COLOR_BANNER_OFF_ROUTE else COLOR_BANNER_NORMAL
        card?.setCardBackgroundColor(Color.parseColor(bgHex))
        tvArrow?.text = update.arrowGlyph
        tvInstruction?.text = update.instructionText
        val nextDist = RouteNavigationEngine.formatDistanceVn(update.distanceToNextM)
        val remDist = RouteNavigationEngine.formatDistanceVn(update.remainingRouteM)
        tvDistance?.text = "$nextDist • Còn $remDist"

        (voiceView as? TextView)?.text = if (voiceEnabled) "LOA BẬT" else "LOA TẮT"
        voiceView?.alpha = if (voiceEnabled) 1.0f else 0.55f

        (headingView as? TextView)?.text = if (followHeading) "XOAY 3D" else "TỰ DO"
        headingView?.alpha = if (followHeading) 1.0f else 0.55f
    }

    private fun clearGuideRoute() {
        guideOuterLine?.remove()
        guideOuterLine = null
        guideInnerLine?.remove()
        guideInnerLine = null
        startMarker?.remove()
        startMarker = null
        endMarker?.remove()
        endMarker = null
    }

    private fun createNavigationChevronBitmap(): BitmapDescriptor {
        val size = PUCK_BITMAP_SIZE
        val center = size / 2f
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(COLOR_PUCK_HALO)
            style = Paint.Style.FILL
        }
        canvas.drawCircle(center, center, size * 0.46f, haloPaint)

        val badgeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        canvas.drawCircle(center, center, size * 0.35f, badgeFillPaint)

        val badgeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(COLOR_PUCK_RING)
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawCircle(center, center, size * 0.35f, badgeStrokePaint)

        val chevronPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(COLOR_PUCK_CHEVRON)
            style = Paint.Style.FILL
        }
        val chevronPath = Path().apply {
            moveTo(center, size * 0.21f)
            lineTo(size * 0.70f, size * 0.69f)
            lineTo(center, size * 0.56f)
            lineTo(size * 0.30f, size * 0.69f)
            close()
        }
        canvas.drawPath(chevronPath, chevronPaint)
        return BitmapDescriptorFactory.fromBitmap(bitmap)
    }

    companion object {
        private const val COLOR_ROUTE_OUTLINE = "#1565C0"
        private const val COLOR_ROUTE_CORE = "#4285F4"
        private const val COLOR_BANNER_OFF_ROUTE = "#C2410C"
        private const val COLOR_BANNER_NORMAL = "#0F5338"
        private const val COLOR_PUCK_CHEVRON = "#1A73E8"
        private const val COLOR_PUCK_RING = "#90CAF9"
        private const val COLOR_PUCK_HALO = "#331A73E8"
        private const val CAMERA_ANIM_MS = 600
        private const val PUCK_BITMAP_SIZE = 96
    }
}
