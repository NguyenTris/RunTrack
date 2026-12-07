package com.example.runtrack

import com.example.runtrack.network.model.community.MatchDrawingResponse
import com.example.runtrack.network.model.dashboard.RoutePointDto
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit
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

    fun snapToRealRoad(rawPoints: List<RoutePointDto>, areaLabel: String): MatchDrawingResponse {
        val (closedPoints, isClosed) = GpsArtDrawingState.applyAutoCloseLoop(rawPoints)
        var waypoints = GpsArtDrawingState.simplifyDouglasPeucker(closedPoints, 0.025, 18)
        if (isClosed && waypoints.size >= 2 && waypoints.last() != waypoints.first()) {
            waypoints = waypoints.dropLast(1) + waypoints.first()
        }
        if (waypoints.size < 2) {
            return rejected(areaLabel, isClosed, "Nét vẽ quá ngắn để bám đường đi bộ")
        }
        if (waypoints.size >= 3) {
            waypoints = filterByOsrmMatch(waypoints, isClosed)
        }
        val routeJson = fetchJson("$OSRM_BASE/route/v1/foot/${formatCoords(waypoints)}?overview=full&geometries=geojson&continue_straight=true")
            ?: return rejected(areaLabel, isClosed, REASON_NETWORK)
        return parseRouteResponse(routeJson, areaLabel, isClosed)
    }

    private fun filterByOsrmMatch(waypoints: List<RoutePointDto>, isClosed: Boolean): List<RoutePointDto> {
        val url = "$OSRM_BASE/match/v1/foot/${formatCoords(waypoints)}?overview=full&geometries=geojson&tidy=true&gaps=ignore"
        val json = fetchJson(url) ?: return waypoints
        if (json.get("code")?.asString != "Ok") return waypoints
        val tracepoints = json.getAsJsonArray("tracepoints") ?: return waypoints
        val kept = ArrayList<RoutePointDto>(tracepoints.size())
        for (i in 0 until minOf(tracepoints.size(), waypoints.size)) {
            val elem = tracepoints.get(i)
            if (elem != null && !elem.isJsonNull) {
                val dist = elem.asJsonObject.get("distance")?.asDouble ?: Double.MAX_VALUE
                if (dist <= 150.0) kept.add(waypoints[i])
            }
        }
        if (kept.size < 2) return waypoints
        if (isClosed && kept.size >= 3 && kept.last() != kept.first()) {
            kept.add(kept.first())
        }
        return kept
    }

    private fun parseRouteResponse(json: JsonObject, areaLabel: String, isClosed: Boolean): MatchDrawingResponse {
        if (json.get("code")?.asString != "Ok") return rejected(areaLabel, isClosed, REASON_OFF_ROAD)
        val routes = json.getAsJsonArray("routes")
        if (routes == null || routes.size() == 0) return rejected(areaLabel, isClosed, REASON_OFF_ROAD)
        val waypointDists = extractWaypointDistances(json)
        if (!GpsArtDrawingState.isWithinRoadProximity(waypointDists)) {
            return rejected(areaLabel, isClosed, REASON_OFF_ROAD)
        }
        val routeObj = routes.get(0).asJsonObject
        val distanceMeters = routeObj.get("distance")?.asDouble ?: 0.0
        if (distanceMeters < 30.0) {
            return rejected(areaLabel, isClosed, "Tuyến đường bám quá ngắn (< 30m), hãy vẽ dài hơn")
        }
        val coords = routeObj.getAsJsonObject("geometry")?.getAsJsonArray("coordinates")
        val rawSnapped = parseGeoJsonCoords(coords)
        val snappedPoints = GpsArtDrawingState.simplifyRoutePoints(rawSnapped, 180)
        if (snappedPoints.size < 2) return rejected(areaLabel, isClosed, REASON_OFF_ROAD)
        val score = (100.0 - waypointDists.average() * 0.4).roundToInt().coerceIn(60, 99)
        val distKm = ((distanceMeters / 1000.0) * 100.0).roundToInt() / 100.0
        return MatchDrawingResponse(
            id = 9001,
            name = "Tuyến Vẽ Tay",
            distance_km = distKm,
            city = areaLabel,
            icon_key = "pencil",
            snapped = true,
            match_score = score,
            closed_loop = isClosed,
            points = snappedPoints
        )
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

    private fun parseGeoJsonCoords(coords: com.google.gson.JsonArray?): List<RoutePointDto> {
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
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        return runCatching {
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) null
                else resp.body()?.string()?.let { JsonParser().parse(it).asJsonObject }
            }
        }.getOrNull()
    }

    private fun rejected(areaLabel: String, isClosed: Boolean, reason: String): MatchDrawingResponse =
        MatchDrawingResponse(
            id = 9001,
            name = "Tuyến Vẽ Tay",
            city = areaLabel,
            icon_key = "pencil",
            snapped = false,
            closed_loop = isClosed,
            reason = reason
        )
}
