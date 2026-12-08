package com.example.runtrack

import com.example.runtrack.network.model.community.MatchDrawingResponse
import com.example.runtrack.network.model.dashboard.RoutePointDto
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

object OsrmDirectSnapClient {

    private const val OSRM_BASE = "https://router.project-osrm.org"
    private const val USER_AGENT = "RunTrackAndroid/1.0"
    private const val REASON_OFF_ROAD = "Nét vẽ quá xa đường đi bộ (trên mặt nước hoặc vùng trống)"
    private const val REASON_NETWORK = "Không kết nối được dịch vụ bản đồ OSRM — kiểm tra mạng hoặc tắt Snap-to-Road"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    fun snapToRealRoad(
        rawPoints: List<RoutePointDto>,
        areaLabel: String,
        routeMode: String = GpsArtRouteOptimizer.MODE_SHORTEST,
        targetDistanceKm: Double? = null,
        pruneRedundant: Boolean = true
    ): MatchDrawingResponse {
        val mode = GpsArtRouteOptimizer.normalizeRouteMode(routeMode)
        val validTarget = targetDistanceKm?.takeIf { GpsArtRouteOptimizer.isValidTargetDistanceKm(it) }
        val (closedPoints, isClosed) = GpsArtDrawingState.applyAutoCloseLoop(rawPoints)
        val workingPoints = applyInitialShapeScale(closedPoints, mode, validTarget)
        val firstAttempt = executeSnapPass(workingPoints, areaLabel, isClosed, mode, validTarget, pruneRedundant)
        if (!firstAttempt.snapped || mode != GpsArtRouteOptimizer.MODE_SHAPE_DISTANCE || validTarget == null) {
            return firstAttempt
        }
        val ratioError = abs(firstAttempt.distance_km - validTarget) / validTarget
        if (firstAttempt.distance_km <= 0.05 || ratioError <= 0.12) return firstAttempt
        val refineFactor = (validTarget / firstAttempt.distance_km).coerceIn(0.35, 3.0)
        val refinedPoints = GpsArtRouteOptimizer.scaleShapePoints(workingPoints, refineFactor)
        val secondAttempt = executeSnapPass(refinedPoints, areaLabel, isClosed, mode, validTarget, pruneRedundant)
        return if (secondAttempt.snapped) secondAttempt else firstAttempt
    }

    private fun applyInitialShapeScale(
        points: List<RoutePointDto>,
        mode: String,
        targetKm: Double?
    ): List<RoutePointDto> {
        if (mode != GpsArtRouteOptimizer.MODE_SHAPE_DISTANCE || targetKm == null) return points
        val rawKm = GpsArtDrawingState.computePathDistanceKm(points)
        if (rawKm <= 0.05) return points
        val factor = (targetKm / (rawKm * 1.15)).coerceIn(0.25, 4.0)
        return GpsArtRouteOptimizer.scaleShapePoints(points, factor)
    }

    private fun executeSnapPass(
        points: List<RoutePointDto>,
        areaLabel: String,
        isClosed: Boolean,
        mode: String,
        targetKm: Double?,
        pruneRedundant: Boolean
    ): MatchDrawingResponse {
        var waypoints = GpsArtDrawingState.simplifyDouglasPeucker(points, 0.020, 20)
        if (isClosed && waypoints.size >= 2 && waypoints.last() != waypoints.first()) {
            waypoints = waypoints.dropLast(1) + waypoints.first()
        }
        if (waypoints.size < 2) {
            return rejected(areaLabel, isClosed, mode, targetKm, "Nét vẽ quá ngắn để bám đường đi bộ")
        }
        if (waypoints.size >= 3) {
            waypoints = filterByOsrmMatch(waypoints, isClosed)
        }
        val url = "$OSRM_BASE/route/v1/foot/${formatCoords(waypoints)}" +
            "?overview=full&geometries=geojson&continue_straight=false&alternatives=true&steps=true"
        val routeJson = fetchJson(url) ?: return rejected(areaLabel, isClosed, mode, targetKm, REASON_NETWORK)
        return parseRouteResponse(routeJson, areaLabel, isClosed, mode, targetKm, pruneRedundant)
    }

    private fun filterByOsrmMatch(waypoints: List<RoutePointDto>, isClosed: Boolean): List<RoutePointDto> {
        val url = "$OSRM_BASE/match/v1/foot/${formatCoords(waypoints)}?overview=full&geometries=geojson&tidy=true&gaps=ignore"
        val json = fetchJson(url) ?: return waypoints
        if (json.get("code")?.asString != "Ok") return waypoints
        val tracepoints = json.getAsJsonArray("tracepoints") ?: return waypoints
        val kept = ArrayList<RoutePointDto>(tracepoints.size())
        for (i in 0 until minOf(tracepoints.size(), waypoints.size)) {
            extractSnappedTracepoint(tracepoints.get(i))?.let { kept.add(it) }
        }
        if (kept.size < 2) return waypoints
        if (isClosed && kept.size >= 3 && kept.last() != kept.first()) {
            kept.add(kept.first())
        }
        return kept
    }

    private fun extractSnappedTracepoint(elem: com.google.gson.JsonElement?): RoutePointDto? {
        if (elem == null || elem.isJsonNull || !elem.isJsonObject) return null
        val obj = elem.asJsonObject
        val dist = obj.get("distance")?.asDouble ?: Double.MAX_VALUE
        if (dist > 65.0) return null
        val loc = obj.getAsJsonArray("location") ?: return null
        if (loc.size() < 2) return null
        return RoutePointDto(lat = loc.get(1).asDouble, lng = loc.get(0).asDouble)
    }

    private fun parseRouteResponse(
        json: JsonObject,
        areaLabel: String,
        isClosed: Boolean,
        mode: String,
        targetKm: Double?,
        pruneRedundant: Boolean
    ): MatchDrawingResponse {
        if (json.get("code")?.asString != "Ok") return rejected(areaLabel, isClosed, mode, targetKm, REASON_OFF_ROAD)
        val routeObjects = extractRouteObjects(json.getAsJsonArray("routes"))
        if (routeObjects.isEmpty()) return rejected(areaLabel, isClosed, mode, targetKm, REASON_OFF_ROAD)
        val waypointDists = extractWaypointDistances(json)
        if (!GpsArtDrawingState.isWithinRoadProximity(waypointDists)) {
            return rejected(areaLabel, isClosed, mode, targetKm, REASON_OFF_ROAD)
        }
        val routeObj = GpsArtRouteOptimizer.selectBestRoute(routeObjects, mode)
            ?: return rejected(areaLabel, isClosed, mode, targetKm, REASON_OFF_ROAD)
        val distanceMeters = routeObj.get("distance")?.asDouble ?: 0.0
        if (distanceMeters < 30.0) {
            return rejected(areaLabel, isClosed, mode, targetKm, "Tuyến đường bám quá ngắn (< 30m), hãy vẽ dài hơn")
        }
        val rawSnapped = parseGeoJsonCoords(routeObj.getAsJsonObject("geometry")?.getAsJsonArray("coordinates"))
        val preserved = GpsArtRouteOptimizer.preserveRoadGeometry(rawSnapped, 1.5, 1200)
        val (finalPoints, prunedCount) = if (pruneRedundant) {
            GpsArtRouteOptimizer.pruneRedundantSegments(preserved)
        } else {
            preserved to 0
        }
        if (finalPoints.size < 2) return rejected(areaLabel, isClosed, mode, targetKm, REASON_OFF_ROAD)
        val effectiveKm = if (prunedCount > 0) GpsArtDrawingState.computePathDistanceKm(finalPoints) else distanceMeters / 1000.0
        val distKm = (effectiveKm * 100.0).roundToInt() / 100.0
        val score = (100.0 - waypointDists.average() * 0.5).roundToInt().coerceIn(65, 99)
        return MatchDrawingResponse(
            id = 9001,
            name = "Tuyến Vẽ Tay",
            distance_km = distKm,
            city = areaLabel,
            icon_key = "pencil",
            snapped = true,
            match_score = score,
            closed_loop = isClosed,
            route_mode = mode,
            pruned_segments = prunedCount,
            target_distance_km = targetKm,
            optimization_note = buildOptimizationNote(mode, prunedCount, targetKm, distKm),
            points = finalPoints
        )
    }

    private fun buildOptimizationNote(mode: String, pruned: Int, targetKm: Double?, actualKm: Double): String {
        val parts = mutableListOf("Chế độ: ${GpsArtRouteOptimizer.modeDisplayLabel(mode)}")
        if (pruned > 0) parts.add("đã cắt $pruned đoạn thừa")
        if (targetKm != null) {
            parts.add(String.format(Locale.US, "mục tiêu %.1f km (thực tế %.2f km)", targetKm, actualKm))
        }
        return parts.joinToString(" • ")
    }

    private fun extractRouteObjects(arr: JsonArray?): List<JsonObject> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { elem -> if (elem != null && elem.isJsonObject) elem.asJsonObject else null }
    }

    private fun extractWaypointDistances(json: JsonObject): List<Double> {
        val arr = json.getAsJsonArray("waypoints") ?: return emptyList()
        val dists = ArrayList<Double>(arr.size())
        for (elem in arr) {
            if (elem != null && elem.isJsonObject) {
                elem.asJsonObject.get("distance")?.asDouble?.let { dists.add(it) }
            }
        }
        return dists
    }

    private fun parseGeoJsonCoords(coords: JsonArray?): List<RoutePointDto> {
        if (coords == null) return emptyList()
        val result = ArrayList<RoutePointDto>(coords.size())
        for (elem in coords) {
            val pair = elem.asJsonArray
            if (pair != null && pair.size() >= 2) {
                result.add(RoutePointDto(lat = pair.get(1).asDouble, lng = pair.get(0).asDouble))
            }
        }
        return result
    }

    private fun formatCoords(points: List<RoutePointDto>): String =
        points.joinToString(";") { String.format(Locale.US, "%.6f,%.6f", it.lng, it.lat) }

    private fun fetchJson(url: String): JsonObject? {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build()
        return runCatching {
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) null
                else resp.body()?.string()?.let { JsonParser().parse(it).asJsonObject }
            }
        }.getOrNull()
    }

    private fun rejected(
        areaLabel: String,
        isClosed: Boolean,
        mode: String,
        targetKm: Double?,
        reason: String
    ): MatchDrawingResponse = MatchDrawingResponse(
        id = 9001,
        name = "Tuyến Vẽ Tay",
        city = areaLabel,
        icon_key = "pencil",
        snapped = false,
        closed_loop = isClosed,
        reason = reason,
        route_mode = mode,
        target_distance_km = targetKm
    )
}
