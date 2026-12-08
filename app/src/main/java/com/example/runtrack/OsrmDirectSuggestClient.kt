package com.example.runtrack

import com.example.runtrack.network.model.community.GpsArtRouteDto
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

object OsrmDirectSuggestClient {

    private const val OSRM_FOOT_BASE = "https://router.project-osrm.org/route/v1/foot"
    private const val USER_AGENT = "RunTrackAndroid/1.0"
    private val HEADINGS = listOf(0.0, 60.0, 120.0, 180.0, 240.0, 300.0)

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private data class Candidate(
        val heading: Double,
        val distanceKm: Double,
        val points: List<RoutePointDto>,
        val rank: GpsArtRouteOptimizer.LoopCandidateRank
    )

    fun suggestTargetLoopRoute(
        lat: Double,
        lon: Double,
        areaLabel: String,
        targetDistanceKm: Double,
        routeMode: String = GpsArtRouteOptimizer.MODE_LOW_TRAFFIC
    ): GpsArtRouteDto? {
        if (!GpsArtRouteOptimizer.isValidTargetDistanceKm(targetDistanceKm)) return null
        val minDistM = (targetDistanceKm * 350.0).coerceIn(150.0, 400.0)
        val initSpan = (targetDistanceKm / 3.8).coerceIn(0.10, 10.0)
        val probes = HEADINGS.mapNotNull { heading ->
            val routed = fetchLoopRoute(lat, lon, initSpan, heading, routeMode, minDistM) ?: return@mapNotNull null
            val rank = GpsArtRouteOptimizer.rankLoopCandidate(lat, lon, routed.second, routed.first, targetDistanceKm)
            Candidate(heading, routed.first, routed.second, rank)
        }
        if (probes.isEmpty()) return null
        val topCandidates = probes.sortedBy { it.rank }.take(2)
        val best = topCandidates.map { refineCandidate(it, lat, lon, initSpan, targetDistanceKm, routeMode, minDistM) }
            .minByOrNull { it.rank } ?: return null
        val roundedKm = (best.distanceKm * 100.0).roundToInt() / 100.0
        val title = String.format(Locale.US, "Lộ trình mục tiêu %.1fkm", targetDistanceKm)
        return GpsArtRouteDto(
            id = "100",
            name = title,
            distance_km = roundedKm,
            city = areaLabel,
            icon_key = "target",
            points = best.points
        )
    }

    private fun refineCandidate(
        initial: Candidate,
        lat: Double,
        lon: Double,
        initSpan: Double,
        targetKm: Double,
        routeMode: String,
        minDistM: Double
    ): Candidate {
        var best = initial
        var curSpan = initSpan
        var curKm = initial.distanceKm
        repeat(3) {
            if (curKm <= 0.0 || abs(curKm - targetKm) / targetKm <= 0.08) return best
            val factor = (targetKm / curKm).coerceIn(0.35, 2.2)
            curSpan = (curSpan * factor).coerceIn(0.08, 12.0)
            val routed = fetchLoopRoute(lat, lon, curSpan, initial.heading, routeMode, minDistM) ?: return best
            curKm = routed.first
            val rank = GpsArtRouteOptimizer.rankLoopCandidate(lat, lon, routed.second, curKm, targetKm)
            if (rank < best.rank) {
                best = Candidate(initial.heading, curKm, routed.second, rank)
            }
        }
        return best
    }

    private fun fetchLoopRoute(
        lat: Double,
        lon: Double,
        spanKm: Double,
        headingDeg: Double,
        routeMode: String,
        minDistM: Double
    ): Pair<Double, List<RoutePointDto>>? {
        val waypoints = GpsArtRouteOptimizer.buildOffsetLoopWaypoints(lat, lon, spanKm, headingDeg)
        val coordStr = waypoints.joinToString(";") { String.format(Locale.US, "%.6f,%.6f", it.lng, it.lat) }
        val url = "$OSRM_FOOT_BASE/$coordStr?overview=full&geometries=geojson&continue_straight=false&alternatives=true&steps=true"
        val json = fetchJson(url) ?: return null
        if (json.get("code")?.asString != "Ok") return null
        val routes = extractRouteObjects(json.getAsJsonArray("routes"))
        val best = GpsArtRouteOptimizer.selectBestRoute(routes, routeMode) ?: return null
        val distanceM = best.get("distance")?.asDouble ?: 0.0
        if (distanceM < minDistM) return null
        val rawCoords = parseGeoJsonCoords(best.getAsJsonObject("geometry")?.getAsJsonArray("coordinates"))
        if (rawCoords.size < 4) return null
        val (pruned, prunedCount) = GpsArtRouteOptimizer.pruneRedundantSegments(rawCoords)
        val preserved = GpsArtRouteOptimizer.preserveRoadGeometry(pruned, 1.5, 1200)
        if (preserved.size < 2) return null
        val effectiveKm = if (prunedCount > 0) GpsArtDrawingState.computePathDistanceKm(preserved) else distanceM / 1000.0
        if (effectiveKm * 1000.0 < minDistM) return null
        return effectiveKm to preserved
    }

    private fun extractRouteObjects(arr: JsonArray?): List<JsonObject> =
        arr?.mapNotNull { if (it != null && it.isJsonObject) it.asJsonObject else null } ?: emptyList()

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

    private fun fetchJson(url: String): JsonObject? {
        val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null
                else resp.body()?.string()?.let { JsonParser().parse(it).asJsonObject }
            }
        }.getOrNull()
    }
}
