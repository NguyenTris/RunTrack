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
import java.util.concurrent.atomic.AtomicLong

data class DrawnRouteResolution(
    val route: GpsArtRouteDto?,
    val isSnapped: Boolean,
    val accepted: Boolean,
    val closedLoop: Boolean,
    val statusDesc: String,
    val progressPercent: Int,
    val errorReason: String? = null,
    val routeMode: String = GpsArtRouteOptimizer.MODE_SHORTEST,
    val prunedSegments: Int = 0,
    val optimizationNote: String? = null
)

object SavedGpsRouteStore {
    private const val PREFS_NAME = "runtrack_saved_gps_art"
    private const val KEY_SAVED_ROUTES = "saved_routes_json"
    private const val MAX_SAVED_ROUTES = 15
    private val gson = Gson()
    private val idSeq = AtomicLong(0L)

    fun getSavedRoutes(context: Context): List<GpsArtRouteDto> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_SAVED_ROUTES, null)
            ?: return emptyList()
        return runCatching {
            val type = object : TypeToken<List<GpsArtRouteDto>>() {}.type
            gson.fromJson<List<GpsArtRouteDto>>(raw, type).orEmpty()
        }.getOrDefault(emptyList())
    }

    fun saveRoute(context: Context, route: GpsArtRouteDto): List<GpsArtRouteDto> {
        val existing = getSavedRoutes(context)
        val routeToSave = if (route.id == "9001" || route.id == "100") {
            val existingIds = existing.mapTo(HashSet()) { it.id }
            var candidateId = "saved_${System.currentTimeMillis()}"
            while (!existingIds.add(candidateId)) {
                candidateId = "saved_${System.currentTimeMillis()}_${idSeq.incrementAndGet()}"
            }
            route.copy(id = candidateId)
        } else route
        val updated = (listOf(routeToSave) + existing.filterNot { it.id == routeToSave.id }).take(MAX_SAVED_ROUTES)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putString(KEY_SAVED_ROUTES, gson.toJson(updated)).apply()
        return updated
    }
}

object GpsArtRouteEditorHelper {

    fun projectPointsToGeo(map: GoogleMap, screenPoints: List<Point>): List<RoutePointDto> {
        val projection = map.projection
        return screenPoints.mapNotNull { pt ->
            runCatching { projection.fromScreenLocation(pt).let { RoutePointDto(it.latitude, it.longitude) } }.getOrNull()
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

    fun updateDrawingToolbar(root: View, isDrawMode: Boolean, isCanvasDrawing: Boolean, canUndo: Boolean, canRedo: Boolean, hasPoints: Boolean) {
        val pencil = root.findViewById<View>(R.id.btn_draw_pencil)
        val pencilActive = isDrawMode && isCanvasDrawing
        pencil?.setBackgroundResource(if (pencilActive) R.drawable.hud_badge_cyan else R.drawable.bg_sub_card)
        pencil?.alpha = if (pencilActive) 1.0f else if (isDrawMode) 0.65f else 0.5f
        setToolState(root.findViewById(R.id.btn_draw_eraser), hasPoints)
        setToolState(root.findViewById(R.id.btn_draw_undo), canUndo)
        setToolState(root.findViewById(R.id.btn_draw_redo), canRedo)
    }

    private fun setToolState(view: View?, enabled: Boolean) {
        view?.isEnabled = enabled
        view?.alpha = if (enabled) 1.0f else 0.4f
    }

    fun bindEngineStatus(root: View, desc: String, percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        root.findViewById<TextView>(R.id.tv_ai_engine_desc)?.text = desc
        root.findViewById<TextView>(R.id.tv_ai_engine_percent)?.text = "$clamped% Hoàn Tất"
        root.findViewById<ProgressBar>(R.id.progress_ai_engine)?.progress = clamped
    }

    fun formatStartPointLabel(lat: Double?, lon: Double?): String =
        if (lat != null && lon != null) String.format(Locale.US, "Xuất phát: %.4f, %.4f", lat, lon)
        else "Xuất phát: Vị trí GPS hiện tại"

    fun updateRouteControlsUi(root: View, isDrawMode: Boolean, isPickingStart: Boolean, startPointLabel: String) {
        val ctx = root.context
        val activeColor = ContextCompat.getColor(ctx, R.color.tab_active_text)
        val inactiveColor = ContextCompat.getColor(ctx, R.color.text_primary)
        root.findViewById<View>(R.id.layout_suggest_controls)?.visibility = if (isDrawMode) View.GONE else View.VISIBLE
        root.findViewById<View>(R.id.tv_draw_shortest_hint)?.visibility = if (isDrawMode) View.VISIBLE else View.GONE
        val pickBtn = root.findViewById<TextView>(R.id.btn_pick_start_point)
        applyChipStyle(pickBtn, isPickingStart, activeColor, inactiveColor)
        pickBtn?.text = if (isPickingStart) "CHẠM BẢN ĐỒ ĐỂ CHỌN..." else "CHỌN ĐIỂM XUẤT PHÁT"
        root.findViewById<TextView>(R.id.tv_start_point_status)?.text = startPointLabel
    }

    fun bindRouteOptionListeners(root: View, onPickStartClick: () -> Unit, onResetStartClick: () -> Unit, onApplyClick: () -> Unit) {
        root.findViewById<View>(R.id.btn_pick_start_point)?.setOnClickListener { onPickStartClick() }
        root.findViewById<View>(R.id.btn_reset_start_gps)?.setOnClickListener { onResetStartClick() }
        root.findViewById<View>(R.id.btn_apply_route_options)?.setOnClickListener { onApplyClick() }
    }

    fun bindSuggestedRouteSelection(root: View?, map: GoogleMap?, route: GpsArtRouteDto, areaLabel: String, routeMode: String, targetDistanceKm: Double?) {
        val modeLabel = GpsArtRouteOptimizer.modeDisplayLabel(routeMode)
        val targetInfo = targetDistanceKm?.let { " • mục tiêu ${String.format(Locale.US, "%.1f", it)} km" }.orEmpty()
        root?.let {
            GpsArtMapHelper.bindRouteMetrics(it, route, areaLabel, true)
            bindTerrainSummary(it, route, true, routeMode, 0)
            bindEngineStatus(it, "Tuyến GPS thật quanh $areaLabel • $modeLabel$targetInfo (${route.points.size} tọa độ).", 100)
        }
        map?.let { GpsArtMapHelper.drawRouteOnMap(it, route) }
    }

    private fun applyChipStyle(view: TextView?, active: Boolean, activeColor: Int, inactiveColor: Int) {
        view ?: return
        view.setBackgroundResource(if (active) R.drawable.bg_segment_active else R.drawable.bg_segment_inactive)
        view.setTextColor(if (active) activeColor else inactiveColor)
    }

    fun bindTerrainSummary(
        root: View,
        route: GpsArtRouteDto?,
        isSnapped: Boolean,
        routeMode: String = GpsArtRouteOptimizer.MODE_SHORTEST,
        prunedSegments: Int = 0
    ) {
        val titleView = root.findViewById<TextView>(R.id.tv_terrain_title)
        val subView = root.findViewById<TextView>(R.id.tv_terrain_sub)
        if (route == null || route.points.isEmpty()) {
            titleView?.text = "Chưa Có Tuyến"
            subView?.text = "Chọn gợi ý hoặc vẽ tay"
            return
        }
        val modeLabel = GpsArtRouteOptimizer.modeDisplayLabel(routeMode)
        titleView?.text = if (isSnapped) "Đường Phố Thật" else "Phác Thảo Tự Do"
        subView?.text = if (isSnapped) {
            val prunedText = if (prunedSegments > 0) " • cắt $prunedSegments đoạn thừa" else ""
            "$modeLabel • ${route.points.size} điểm$prunedText"
        } else {
            "${route.points.size} điểm vẽ tay"
        }
    }

    fun bindSuggestionsCount(root: View, count: Int) {
        root.findViewById<TextView>(R.id.tv_suggestions_count)?.text = "TẤT CẢ ($count)"
    }

    fun resetEmptyDrawingMetrics(root: View, areaLabel: String, isSnapEnabled: Boolean) {
        root.findViewById<TextView>(R.id.tv_map_route_badge)?.text = "CHẠM BẢN ĐỒ ĐỂ VẼ"
        root.findViewById<TextView>(R.id.tv_map_location_badge)?.text = areaLabel
        root.findViewById<TextView>(R.id.tv_route_distance_value)?.text = "-- KM"
        root.findViewById<TextView>(R.id.tv_route_turns_sub)?.text = "Chạm hoặc quẹt trên bản đồ"
        root.findViewById<TextView>(R.id.tv_route_accuracy_value)?.text = if (isSnapEnabled) "OSRM ROAD" else "VẼ TỰ DO"
        root.findViewById<TextView>(R.id.tv_route_eta_value)?.text = "-- PHÚT"
        bindTerrainSummary(root, null, isSnapEnabled)
        bindEngineStatus(
            root,
            if (isSnapEnabled) "Sẵn sàng vẽ tay và tự động bám đường phố OSRM." else "Sẵn sàng phác thảo tự do trên bản đồ.",
            0
        )
    }

    fun bindSinglePointUi(root: View?, map: GoogleMap?, pts: List<RoutePointDto>, areaLabel: String, isSnapEnabled: Boolean) {
        map?.let { GpsArtMapHelper.drawCustomPath(it, pts, false, "Điểm xuất phát") }
        root?.let {
            resetEmptyDrawingMetrics(it, areaLabel, isSnapEnabled)
            it.findViewById<TextView>(R.id.tv_map_route_badge)?.text = "ĐÃ CHỌN ĐIỂM ĐẦU • CHẠM/VẼ TIẾP"
            bindEngineStatus(it, "Đã chọn điểm xuất phát. Chạm thêm điểm hoặc vẽ nét nối tiếp.", 10)
        }
    }

    fun bindRouteVisuals(
        root: View?,
        map: GoogleMap?,
        route: GpsArtRouteDto,
        isSnapped: Boolean,
        areaLabel: String,
        statusDesc: String,
        progressPercent: Int,
        routeMode: String = GpsArtRouteOptimizer.MODE_SHORTEST,
        prunedSegments: Int = 0
    ) {
        map?.let { GpsArtMapHelper.drawCustomPath(it, route.points, isSnapped, route.name) }
        root?.let {
            GpsArtMapHelper.bindRouteMetrics(it, route, areaLabel, isSnapped)
            bindTerrainSummary(it, route, isSnapped, routeMode, prunedSegments)
            bindEngineStatus(it, statusDesc, progressPercent)
        }
    }

    fun restoreAfterReject(
        root: View?, map: GoogleMap?, remaining: List<RoutePointDto>, prevRoute: GpsArtRouteDto?,
        areaLabel: String, isSnapEnabled: Boolean, rollbackOnReject: Boolean, reason: String
    ): GpsArtRouteDto? {
        if (remaining.size >= 2 && rollbackOnReject && prevRoute != null) {
            bindRouteVisuals(root, map, prevRoute, isSnapEnabled, areaLabel, reason, 0)
            return prevRoute
        }
        if (remaining.size >= 2 && !rollbackOnReject) {
            val fallback = resolveFreehand(remaining, false, areaLabel).route
            map?.let { GpsArtMapHelper.drawCustomPath(it, remaining, false, "Nét vẽ gốc") }
            root?.let {
                if (fallback != null) {
                    GpsArtMapHelper.bindRouteMetrics(it, fallback, areaLabel, false)
                    bindTerrainSummary(it, fallback, false)
                }
                bindEngineStatus(it, "$reason — đang giữ nét vẽ gốc", 0)
            }
            return fallback
        }
        if (remaining.size == 1) {
            bindSinglePointUi(root, map, remaining, areaLabel, isSnapEnabled)
        } else {
            map?.clear()
            root?.let { resetEmptyDrawingMetrics(it, areaLabel, isSnapEnabled) }
        }
        root?.let { bindEngineStatus(it, reason, 0) }
        return null
    }

    fun mergeSavedAndLoaded(saved: List<GpsArtRouteDto>, loaded: List<GpsArtRouteDto>): List<GpsArtRouteDto> {
        val seenIds = HashSet<String>()
        return (saved + loaded).filter { seenIds.add(it.id) }
    }

    fun shareRoute(context: Context, route: GpsArtRouteDto, areaLabel: String) {
        val area = route.city.ifBlank { areaLabel }
        val dist = String.format(Locale.US, "%.2f km", route.distance_km)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, route.name)
            putExtra(Intent.EXTRA_TEXT, "Tuyến chạy RunTrack: ${route.name}\nKhu vực: $area\nCự ly: $dist")
        }
        context.startActivity(Intent.createChooser(intent, "Chia sẻ tuyến chạy"))
    }

    suspend fun resolveDrawnRoute(
        rawPoints: List<RoutePointDto>,
        areaLabel: String,
        snapToRoad: Boolean,
        routeMode: String = GpsArtRouteOptimizer.MODE_SHORTEST,
        targetDistanceKm: Double? = null,
        pruneRedundant: Boolean = true
    ): DrawnRouteResolution {
        val mode = GpsArtRouteOptimizer.normalizeRouteMode(routeMode)
        val validTarget = targetDistanceKm?.takeIf { GpsArtRouteOptimizer.isValidTargetDistanceKm(it) }
        val (closedPoints, isClosed) = GpsArtDrawingState.applyAutoCloseLoop(rawPoints)
        if (!snapToRoad) return resolveFreehand(closedPoints, isClosed, areaLabel)
        var simplified = GpsArtDrawingState.simplifyDouglasPeucker(closedPoints, 0.020, 32)
        if (isClosed && simplified.size >= 2 && simplified.last() != simplified.first()) {
            simplified = simplified.dropLast(1) + simplified.first()
        }
        val request = MatchDrawingRequest(simplified, true, "Tuyến Vẽ Tay", areaLabel, mode, validTarget, pruneRedundant)
        val response = withContext(Dispatchers.IO) { runCatching { ApiClient.instance.matchDrawnRoute(request) }.getOrNull() }
        val body = if (response?.isSuccessful == true) response.body() else null
        if (body != null && body.snapped && body.points.size >= 2) {
            return buildSuccessResolution(body, "Đã bám đường phố thật")
        }
        if (body != null && !body.snapped && !body.reason.isNullOrBlank()) {
            return DrawnRouteResolution(null, false, false, body.closed_loop, body.reason, 0, body.reason, mode)
        }
        val direct = withContext(Dispatchers.IO) {
            OsrmDirectSnapClient.snapToRealRoad(rawPoints, areaLabel, mode, validTarget, pruneRedundant)
        }
        return if (direct.snapped && direct.points.size >= 2) {
            buildSuccessResolution(direct, "Đã bám đường thật qua OSRM")
        } else {
            val reason = direct.reason ?: "Không tìm thấy đường đi bộ quanh nét vẽ"
            DrawnRouteResolution(null, false, false, direct.closed_loop, reason, 0, reason, mode)
        }
    }

    private fun buildSuccessResolution(
        resp: com.example.runtrack.network.model.community.MatchDrawingResponse,
        prefix: String
    ): DrawnRouteResolution {
        val modeLabel = GpsArtRouteOptimizer.modeDisplayLabel(resp.route_mode)
        val extras = mutableListOf("$prefix (${resp.match_score}% khớp)", modeLabel)
        if (resp.pruned_segments > 0) extras.add("cắt ${resp.pruned_segments} đoạn thừa")
        if (!resp.optimization_note.isNullOrBlank()) extras.add(resp.optimization_note)
        return DrawnRouteResolution(
            route = resp.toRouteDto(),
            isSnapped = true,
            accepted = true,
            closedLoop = resp.closed_loop,
            statusDesc = extras.joinToString(" • "),
            progressPercent = resp.match_score,
            routeMode = resp.route_mode,
            prunedSegments = resp.pruned_segments,
            optimizationNote = resp.optimization_note
        )
    }

    private fun resolveFreehand(closedPoints: List<RoutePointDto>, isClosed: Boolean, areaLabel: String): DrawnRouteResolution {
        val dist = GpsArtDrawingState.computePathDistanceKm(closedPoints)
        val route = GpsArtRouteDto("custom_${System.currentTimeMillis()}", if (isClosed) "Tuyến Vẽ Tay (Khép Vòng)" else "Tuyến Vẽ Tay", dist, areaLabel, "pencil", closedPoints)
        val desc = "Chế độ vẽ tự do${if (isClosed) " (khép vòng)" else ""} • ${String.format(Locale.US, "%.2f", dist)} km"
        return DrawnRouteResolution(route, false, true, isClosed, desc, 100)
    }
}
