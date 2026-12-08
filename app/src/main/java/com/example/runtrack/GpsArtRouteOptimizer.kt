package com.example.runtrack

import com.example.runtrack.network.model.dashboard.RoutePointDto
import com.google.gson.JsonObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.round
import kotlin.math.sin

object GpsArtRouteOptimizer {

    const val MODE_SHORTEST = "shortest"
    const val MODE_LOW_TRAFFIC = "low_traffic"
    const val MODE_SHAPE_DISTANCE = "shape_distance"

    const val MIN_TARGET_KM = 0.3
    const val MAX_TARGET_KM = 50.0

    private val HIGH_TRAFFIC_KEYWORDS = listOf(
        "quốc lộ", "quoc lo", "ql", "xa lộ", "xa lo", "đại lộ", "dai lo",
        "cao tốc", "cao toc", "vành đai", "vanh dai", "highway", "expressway",
        "motorway", "trunk", "arterial", "boulevard", "national"
    )

    private val CALM_ROAD_KEYWORDS = listOf(
        "công viên", "cong vien", "park", "hẻm", "hem", "ngõ", "ngo",
        "khu dân cư", "khu dan cu", "ven sông", "ven song", "ven hồ", "ven ho",
        "nội bộ", "noi bo", "đi bộ", "di bo", "path", "trail", "footway", "alley"
    )

    fun normalizeRouteMode(mode: String?): String = when (mode?.trim()?.lowercase(Locale.US)) {
        MODE_LOW_TRAFFIC -> MODE_LOW_TRAFFIC
        MODE_SHAPE_DISTANCE -> MODE_SHAPE_DISTANCE
        else -> MODE_SHORTEST
    }

    fun modeDisplayLabel(mode: String): String = when (normalizeRouteMode(mode)) {
        MODE_LOW_TRAFFIC -> "Ít xe cộ"
        MODE_SHAPE_DISTANCE -> "Theo hình & KM"
        else -> "Ngắn nhất"
    }

    fun parseTargetDistanceKm(raw: String?): Double? {
        val cleaned = raw?.trim()?.replace(',', '.') ?: return null
        if (cleaned.isEmpty()) return null
        return cleaned.toDoubleOrNull()
    }

    fun isValidTargetDistanceKm(km: Double): Boolean =
        km.isFinite() && km in MIN_TARGET_KM..MAX_TARGET_KM

    fun preserveRoadGeometry(
        points: List<RoutePointDto>,
        toleranceMeters: Double = 1.5,
        maxPoints: Int = 1200
    ): List<RoutePointDto> {
        if (points.size <= 2 || maxPoints <= 0) return points.toList()
        val deduped = deduplicateClosePoints(points, 0.5)
        if (deduped.size <= 2) return deduped
        val epsilonKm = (toleranceMeters.coerceAtLeast(0.1)) / 1000.0
        return GpsArtDrawingState.simplifyDouglasPeucker(deduped, epsilonKm, maxPoints)
    }

    fun pruneRedundantSegments(
        points: List<RoutePointDto>,
        spurProximityMeters: Double = 28.0,
        maxSpurLengthMeters: Double = 600.0
    ): Pair<List<RoutePointDto>, Int> {
        if (points.size < 4) return points.toList() to 0
        var current = deduplicateClosePoints(points, 1.0)
        var prunedCount = 0
        var pass = 0
        while (pass < 8 && current.size >= 4) {
            val cutRange = findRedundantSpan(current, spurProximityMeters, maxSpurLengthMeters)
                ?: findSharpBacktrackSpan(current, spurProximityMeters, maxSpurLengthMeters)
                ?: break
            current = current.subList(0, cutRange.first + 1) + current.subList(cutRange.second, current.size)
            prunedCount++
            pass++
        }
        return current to prunedCount
    }

    fun selectBestRoute(routes: List<JsonObject>, routeMode: String): JsonObject? {
        if (routes.isEmpty()) return null
        val normalized = normalizeRouteMode(routeMode)
        if (normalized != MODE_LOW_TRAFFIC) {
            return routes.minByOrNull { it.get("distance")?.asDouble ?: Double.MAX_VALUE }
        }
        return routes.minByOrNull { scoreLowTrafficRoute(it) }
    }

    fun scaleShapePoints(points: List<RoutePointDto>, scaleFactor: Double): List<RoutePointDto> {
        if (points.size < 2 || !scaleFactor.isFinite() || scaleFactor <= 0.0) return points.toList()
        val clamped = scaleFactor.coerceIn(0.2, 5.0)
        val isClosed = points.size >= 3 &&
            GpsArtDrawingState.haversineKm(points.first().lat, points.first().lng, points.last().lat, points.last().lng) <= 0.01
        val core = if (isClosed) points.dropLast(1) else points
        val centerLat = core.map { it.lat }.average()
        val centerLng = core.map { it.lng }.average()
        val scaled = points.map { pt ->
            RoutePointDto(
                lat = (centerLat + (pt.lat - centerLat) * clamped).coerceIn(-89.9, 89.9),
                lng = (centerLng + (pt.lng - centerLng) * clamped).coerceIn(-179.9, 179.9)
            )
        }
        return if (isClosed) scaled.dropLast(1) + scaled.first() else scaled
    }

    private fun deduplicateClosePoints(points: List<RoutePointDto>, minMeters: Double): List<RoutePointDto> {
        if (points.size < 2) return points.toList()
        val result = ArrayList<RoutePointDto>(points.size)
        result.add(points.first())
        for (i in 1 until points.size) {
            val prev = result.last()
            val cur = points[i]
            val distMeters = GpsArtDrawingState.haversineKm(prev.lat, prev.lng, cur.lat, cur.lng) * 1000.0
            if (distMeters >= minMeters || i == points.lastIndex) {
                result.add(cur)
            }
        }
        return result
    }

    private fun findRedundantSpan(
        pts: List<RoutePointDto>,
        proximityMeters: Double,
        maxSpurLengthMeters: Double
    ): Pair<Int, Int>? {
        val totalLenMeters = GpsArtDrawingState.computePathDistanceKm(pts) * 1000.0
        val maxCutIndices = (pts.size * 0.45).toInt().coerceAtLeast(2)
        for (i in 0 until pts.size - 2) {
            var spanLen = 0.0
            val maxJ = minOf(pts.lastIndex, i + maxCutIndices)
            for (j in (i + 1)..maxJ) {
                spanLen += GpsArtDrawingState.haversineKm(pts[j - 1].lat, pts[j - 1].lng, pts[j].lat, pts[j].lng) * 1000.0
                if (spanLen > maxSpurLengthMeters) break
                if (j < i + 2) continue
                if (i == 0 && j == pts.lastIndex) continue
                val chord = GpsArtDrawingState.haversineKm(pts[i].lat, pts[i].lng, pts[j].lat, pts[j].lng) * 1000.0
                val isSmallLoopOrSpur = chord <= proximityMeters &&
                    spanLen >= chord * 2.0 &&
                    spanLen < totalLenMeters * 0.5 &&
                    isNarrowSpurOrMicroLoop(pts, i, j, spanLen)
                if (isSmallLoopOrSpur) return i to j
            }
        }
        return null
    }

    private fun isNarrowSpurOrMicroLoop(
        pts: List<RoutePointDto>,
        startIdx: Int,
        endIdx: Int,
        spanLen: Double
    ): Boolean {
        if (spanLen <= 65.0) return true
        val origin = pts[startIdx]
        var apex = origin
        var maxOriginDist = -1.0
        for (k in (startIdx + 1)..endIdx) {
            val dist = GpsArtDrawingState.haversineKm(origin.lat, origin.lng, pts[k].lat, pts[k].lng) * 1000.0
            if (dist > maxOriginDist) {
                maxOriginDist = dist
                apex = pts[k]
            }
        }
        val metersPerLat = 111320.0
        val metersPerLng = 111320.0 * max(0.2, cos(Math.toRadians(origin.lat)))
        val bx = (apex.lng - origin.lng) * metersPerLng
        val by = (apex.lat - origin.lat) * metersPerLat
        val abLenSq = bx * bx + by * by
        var maxLateral = 0.0
        for (k in startIdx..endIdx) {
            val px = (pts[k].lng - origin.lng) * metersPerLng
            val py = (pts[k].lat - origin.lat) * metersPerLat
            val lateral = if (abLenSq < 1e-6) {
                hypot(px, py)
            } else {
                val t = ((px * bx + py * by) / abLenSq).coerceIn(0.0, 1.0)
                hypot(px - t * bx, py - t * by)
            }
            if (lateral > maxLateral) maxLateral = lateral
        }
        return maxLateral <= 25.0
    }

    private fun findSharpBacktrackSpan(
        pts: List<RoutePointDto>,
        proximityMeters: Double,
        maxSpurLengthMeters: Double
    ): Pair<Int, Int>? {
        val totalLenMeters = GpsArtDrawingState.computePathDistanceKm(pts) * 1000.0
        if (totalLenMeters <= 0.0) return null
        for (k in 1 until pts.lastIndex) {
            val cosTheta = computeTurnCosine(pts[k - 1], pts[k], pts[k + 1]) ?: continue
            if (cosTheta >= -0.75) continue
            val expanded = expandBacktrackSpan(pts, k, proximityMeters, maxSpurLengthMeters, totalLenMeters)
            if (expanded != null) return expanded
        }
        return null
    }

    private fun computeTurnCosine(prev: RoutePointDto, apex: RoutePointDto, next: RoutePointDto): Double? {
        val metersPerLat = 111320.0
        val metersPerLng = 111320.0 * max(0.2, cos(Math.toRadians(apex.lat)))
        val dx1 = (apex.lng - prev.lng) * metersPerLng
        val dy1 = (apex.lat - prev.lat) * metersPerLat
        val dx2 = (next.lng - apex.lng) * metersPerLng
        val dy2 = (next.lat - apex.lat) * metersPerLat
        val len1 = hypot(dx1, dy1)
        val len2 = hypot(dx2, dy2)
        if (len1 < 1.0 || len2 < 1.0) return null
        return ((dx1 * dx2 + dy1 * dy2) / (len1 * len2)).coerceIn(-1.0, 1.0)
    }

    private fun expandBacktrackSpan(
        pts: List<RoutePointDto>,
        apexIdx: Int,
        proximityMeters: Double,
        maxSpurLengthMeters: Double,
        totalLenMeters: Double
    ): Pair<Int, Int>? {
        var left = apexIdx - 1
        var right = apexIdx + 1
        if (left == 0 && right == pts.lastIndex) return null
        var spanLen = segmentMeters(pts[left], pts[apexIdx]) + segmentMeters(pts[apexIdx], pts[right])
        if (spanLen > maxSpurLengthMeters || spanLen >= totalLenMeters * 0.5) return null
        var bestChord = segmentMeters(pts[left], pts[right])
        while (left > 0 && right < pts.lastIndex) {
            val nextLeft = left - 1
            val nextRight = right + 1
            if (nextLeft == 0 && nextRight == pts.lastIndex) break
            val nextSpan = spanLen + segmentMeters(pts[nextLeft], pts[left]) + segmentMeters(pts[right], pts[nextRight])
            if (nextSpan > maxSpurLengthMeters || nextSpan >= totalLenMeters * 0.5) break
            val nextChord = segmentMeters(pts[nextLeft], pts[nextRight])
            if (nextChord > proximityMeters && nextChord > bestChord) break
            left = nextLeft
            right = nextRight
            spanLen = nextSpan
            bestChord = nextChord
        }
        val shouldPrune = bestChord <= proximityMeters || spanLen >= bestChord * 1.8
        return if (shouldPrune) left to right else null
    }

    private fun segmentMeters(a: RoutePointDto, b: RoutePointDto): Double =
        GpsArtDrawingState.haversineKm(a.lat, a.lng, b.lat, b.lng) * 1000.0

    private fun scoreLowTrafficRoute(route: JsonObject): Double {
        val distanceMeters = route.get("distance")?.asDouble ?: Double.MAX_VALUE
        var penalty = distanceMeters * 0.65
        val legs = route.getAsJsonArray("legs") ?: return penalty
        for (legElem in legs) {
            val steps = legElem?.asJsonObject?.getAsJsonArray("steps") ?: continue
            for (stepElem in steps) {
                val stepObj = stepElem?.asJsonObject ?: continue
                penalty += scoreTrafficStep(stepObj)
            }
        }
        return penalty
    }

    private fun scoreTrafficStep(step: JsonObject): Double {
        val stepDist = step.get("distance")?.asDouble ?: 0.0
        val name = (step.get("name")?.asString ?: "").lowercase(Locale.ROOT)
        val ref = (step.get("ref")?.asString ?: "").lowercase(Locale.ROOT)
        val combined = "$name $ref"
        val maneuverType = step.getAsJsonObject("maneuver")?.get("type")?.asString?.lowercase(Locale.ROOT) ?: ""
        var score = 0.0
        if (HIGH_TRAFFIC_KEYWORDS.any { combined.contains(it) }) score += stepDist * 1.8 + 120.0
        if (CALM_ROAD_KEYWORDS.any { combined.contains(it) }) score -= stepDist * 0.25
        if (maneuverType == "roundabout" || maneuverType == "rotary") score += 90.0
        if (maneuverType == "uturn") score += 160.0
        return score
    }

    fun offsetCoordinate(lat: Double, lon: Double, distanceKm: Double, bearingDeg: Double): RoutePointDto {
        val rad = Math.toRadians(bearingDeg)
        val dLat = (distanceKm * cos(rad)) / 111.32
        val cosLat = max(0.2, cos(Math.toRadians(lat)))
        val dLon = (distanceKm * sin(rad)) / (111.32 * cosLat)
        val newLat = (lat + dLat).coerceIn(-89.9, 89.9)
        val newLon = (((lon + dLon + 180.0) % 360.0) + 360.0) % 360.0 - 180.0
        return RoutePointDto(lat = round(newLat * 1e6) / 1e6, lng = round(newLon * 1e6) / 1e6)
    }

    fun buildOffsetLoopWaypoints(
        lat: Double,
        lon: Double,
        spanKm: Double,
        headingDeg: Double
    ): List<RoutePointDto> {
        val start = RoutePointDto(round(lat * 1e6) / 1e6, round(lon * 1e6) / 1e6)
        val p1 = offsetCoordinate(lat, lon, spanKm * 0.72, (headingDeg - 32.0 + 360.0) % 360.0)
        val p2 = offsetCoordinate(lat, lon, spanKm * 1.15, (headingDeg + 360.0) % 360.0)
        val p3 = offsetCoordinate(lat, lon, spanKm * 0.72, (headingDeg + 32.0 + 360.0) % 360.0)
        return listOf(start, p1, p2, p3, start)
    }

    data class LoopCandidateRank(
        val closureTier: Int,
        val closureTieM: Double,
        val trafficBucket: Double,
        val distErrorKm: Double
    ) : Comparable<LoopCandidateRank> {
        override fun compareTo(other: LoopCandidateRank): Int = compareValuesBy(
            this, other,
            LoopCandidateRank::closureTier,
            LoopCandidateRank::closureTieM,
            LoopCandidateRank::trafficBucket,
            LoopCandidateRank::distErrorKm
        )
    }

    fun rankLoopCandidate(
        startLat: Double,
        startLon: Double,
        points: List<RoutePointDto>,
        actualKm: Double,
        targetKm: Double,
        trafficRatio: Double = 1.0
    ): LoopCandidateRank {
        if (points.isEmpty()) return LoopCandidateRank(9999, Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE)
        val endPt = points.last()
        val closureM = GpsArtDrawingState.haversineKm(startLat, startLon, endPt.lat, endPt.lng) * 1000.0
        val closureTier = if (closureM <= 50.0) 0 else (closureM / 25.0).toInt() + 1
        val closureTie = if (closureTier == 0) 0.0 else round(closureM * 10.0) / 10.0
        val trafficBucket = round(max(0.5, trafficRatio) * 100.0) / 100.0
        val distError = round(abs(actualKm - targetKm) * 1000.0) / 1000.0
        return LoopCandidateRank(closureTier, closureTie, trafficBucket, distError)
    }
}
