package com.example.runtrack

import android.content.Context
import android.content.Intent
import android.graphics.Point
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.model.community.GpsArtRouteDto
import com.example.runtrack.network.model.community.MatchDrawingRequest
import com.example.runtrack.network.model.dashboard.RoutePointDto
import com.google.android.gms.maps.GoogleMap
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

data class DrawnRouteResolution(
    val route: GpsArtRouteDto,
    val isSnapped: Boolean,
    val statusDesc: String,
    val progressPercent: Int
)

object SavedGpsRouteStore {
    private const val PREFS_NAME = "runtrack_saved_gps_art"
    private const val KEY_SAVED_ROUTES = "saved_routes_json"
    private const val MAX_SAVED_ROUTES = 15
    private val gson = Gson()

    fun getSavedRoutes(context: Context): List<GpsArtRouteDto> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SAVED_ROUTES, null) ?: return emptyList()
        return runCatching {
            val type = object : TypeToken<List<GpsArtRouteDto>>() {}.type
            gson.fromJson<List<GpsArtRouteDto>>(raw, type).orEmpty()
        }.getOrDefault(emptyList())
    }

    fun saveRoute(context: Context, route: GpsArtRouteDto): List<GpsArtRouteDto> {
        val existing = getSavedRoutes(context).filterNot { it.id == route.id }
        val updated = (listOf(route) + existing).take(MAX_SAVED_ROUTES)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SAVED_ROUTES, gson.toJson(updated))
            .apply()
        return updated
    }
}

object GpsArtRouteEditorHelper {

    fun projectPointsToGeo(map: GoogleMap, screenPoints: List<Point>): List<RoutePointDto> {
        val projection = map.projection
        return screenPoints.mapNotNull { pt ->
            runCatching {
                val latLng = projection.fromScreenLocation(pt)
                RoutePointDto(latLng.latitude, latLng.longitude)
            }.getOrNull()
        }
    }

    fun updateModeTabs(root: View, isDrawMode: Boolean) {
        val ctx = root.context
        val tabDraw = root.findViewById<TextView>(R.id.tab_draw_manual)
        val tabSuggest = root.findViewById<TextView>(R.id.tab_load_ai_sample)
        val activeColor = ContextCompat.getColor(ctx, R.color.tab_active_text)
        val inactiveColor = ContextCompat.getColor(ctx, R.color.text_primary)

        tabDraw?.setBackgroundResource(if (isDrawMode) R.drawable.bg_segment_active else R.drawable.bg_segment_inactive)
        tabDraw?.setTextColor(if (isDrawMode) activeColor else inactiveColor)

        tabSuggest?.setBackgroundResource(if (!isDrawMode) R.drawable.bg_segment_active else R.drawable.bg_segment_inactive)
        tabSuggest?.setTextColor(if (!isDrawMode) activeColor else inactiveColor)
    }

    fun updateDrawingToolbar(
        root: View,
        isDrawMode: Boolean,
        canUndo: Boolean,
        canRedo: Boolean,
        hasPoints: Boolean
    ) {
        val pencil = root.findViewById<View>(R.id.btn_draw_pencil)
        val eraser = root.findViewById<View>(R.id.btn_draw_eraser)
        val undo = root.findViewById<View>(R.id.btn_draw_undo)
        val redo = root.findViewById<View>(R.id.btn_draw_redo)

        pencil?.alpha = if (isDrawMode) 1.0f else 0.72f
        eraser?.isEnabled = hasPoints
        eraser?.alpha = if (hasPoints) 1.0f else 0.4f
        undo?.isEnabled = canUndo
        undo?.alpha = if (canUndo) 1.0f else 0.4f
        redo?.isEnabled = canRedo
        redo?.alpha = if (canRedo) 1.0f else 0.4f
    }

    fun bindEngineStatus(root: View, desc: String, percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        root.findViewById<TextView>(R.id.tv_ai_engine_desc)?.text = desc
        root.findViewById<TextView>(R.id.tv_ai_engine_percent)?.text = "$clamped% Hoàn Tất"
        root.findViewById<ProgressBar>(R.id.progress_ai_engine)?.progress = clamped
    }

    fun bindTerrainSummary(root: View, route: GpsArtRouteDto?, isSnapped: Boolean) {
        val titleView = root.findViewById<TextView>(R.id.tv_terrain_title)
        val subView = root.findViewById<TextView>(R.id.tv_terrain_sub)
        if (route == null || route.points.isEmpty()) {
            titleView?.text = "Chưa Có Tuyến"
            subView?.text = "Chọn gợi ý hoặc vẽ tay"
            return
        }
        if (isSnapped) {
            titleView?.text = "Đường Phố Thật"
            subView?.text = "${route.points.size} điểm bám OSRM"
        } else {
            titleView?.text = "Phác Thảo Tự Do"
            subView?.text = "${route.points.size} điểm vẽ tay"
        }
    }

    fun bindSuggestionsCount(root: View, count: Int) {
        root.findViewById<TextView>(R.id.tv_suggestions_count)?.text = "TẤT CẢ ($count)"
    }

    fun resetEmptyDrawingMetrics(root: View, areaLabel: String, isSnapEnabled: Boolean) {
        root.findViewById<TextView>(R.id.tv_map_route_badge)?.text = "CHẠM BẢN ĐỒ ĐỂ VẼ"
        root.findViewById<TextView>(R.id.tv_map_location_badge)?.text = areaLabel
        root.findViewById<TextView>(R.id.tv_route_distance_value)?.text = "-- KM"
        root.findViewById<TextView>(R.id.tv_route_turns_sub)?.text = "Quẹt ngón tay trên bản đồ"
        root.findViewById<TextView>(R.id.tv_route_accuracy_value)?.text =
            if (isSnapEnabled) "OSRM ROAD" else "VẼ TỰ DO"
        root.findViewById<TextView>(R.id.tv_route_eta_value)?.text = "-- PHÚT"
        bindTerrainSummary(root, null, isSnapEnabled)
        bindEngineStatus(
            root,
            if (isSnapEnabled) "Sẵn sàng vẽ tay và tự động bám đường phố OSRM."
            else "Sẵn sàng phác thảo tự do trên bản đồ.",
            0
        )
    }

    fun mergeSavedAndLoaded(
        saved: List<GpsArtRouteDto>,
        loaded: List<GpsArtRouteDto>
    ): List<GpsArtRouteDto> {
        val seenIds = HashSet<String>()
        val result = ArrayList<GpsArtRouteDto>(saved.size + loaded.size)
        for (item in saved + loaded) {
            if (seenIds.add(item.id)) result.add(item)
        }
        return result
    }

    fun shareRoute(context: Context, route: GpsArtRouteDto, areaLabel: String) {
        val area = route.city.ifBlank { areaLabel }
        val dist = String.format(Locale.US, "%.2f km", route.distance_km)
        val text = "Tuyến chạy RunTrack: ${route.name}\nKhu vực: $area\nCự ly: $dist"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, route.name)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, "Chia sẻ tuyến chạy"))
    }

    suspend fun resolveDrawnRoute(
        rawPoints: List<RoutePointDto>,
        areaLabel: String,
        snapToRoad: Boolean
    ): DrawnRouteResolution {
        val freeDist = GpsArtDrawingState.computePathDistanceKm(rawPoints)
        val freeRoute = GpsArtRouteDto(
            id = "custom_${System.currentTimeMillis()}",
            name = "Tuyến Vẽ Tay",
            distance_km = freeDist,
            city = areaLabel,
            icon_key = "target",
            points = rawPoints
        )
        if (!snapToRoad) {
            val desc = "Chế độ vẽ tự do • ${String.format(Locale.US, "%.2f", freeDist)} km"
            return DrawnRouteResolution(freeRoute, false, desc, 100)
        }
        val simplified = GpsArtDrawingState.simplifyRoutePoints(rawPoints, 18)
        val response = withContext(Dispatchers.IO) {
            runCatching {
                ApiClient.instance.matchDrawnRoute(
                    MatchDrawingRequest(points = simplified, snap_to_road = true, name = "Tuyến Vẽ Tay", city = areaLabel)
                )
            }.getOrNull()
        }
        val body = if (response?.isSuccessful == true) response.body() else null
        return if (body != null && body.points.size >= 2) {
            val desc = if (body.snapped) "Đã bám đường phố thật (${body.match_score}% khớp)" else "Giữ nét vẽ tự do quanh $areaLabel"
            DrawnRouteResolution(body.toRouteDto(), body.snapped, desc, body.match_score)
        } else {
            DrawnRouteResolution(freeRoute, false, "Không thể kết nối OSRM, giữ nét vẽ tự do", 65)
        }
    }
}
