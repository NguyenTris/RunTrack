package com.example.runtrack

import com.example.runtrack.network.model.dashboard.RoutePointDto
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class GpsArtDrawingState {

    private val undoStack = ArrayDeque<List<RoutePointDto>>()
    private val redoStack = ArrayDeque<List<RoutePointDto>>()
    private var activePoints: List<RoutePointDto> = emptyList()

    fun pushStroke(points: List<RoutePointDto>) {
        if (points.size < 2) return
        undoStack.addLast(activePoints)
        activePoints = points.toList()
        redoStack.clear()
    }

    fun appendStroke(points: List<RoutePointDto>): Boolean {
        if (points.isEmpty()) return false
        val last = activePoints.lastOrNull()
        val tail = if (last != null && haversineKm(last.lat, last.lng, points[0].lat, points[0].lng) < 0.005) {
            points.drop(1)
        } else {
            points
        }
        if (tail.isEmpty()) return false
        undoStack.addLast(activePoints)
        activePoints = activePoints + tail
        redoStack.clear()
        return true
    }

    fun appendPoint(point: RoutePointDto): Boolean = appendStroke(listOf(point))

    fun discardLastStroke(): Boolean {
        if (undoStack.isEmpty()) return false
        activePoints = undoStack.removeLast()
        return true
    }

    fun undo(): Boolean {
        if (undoStack.isEmpty()) return false
        redoStack.addLast(activePoints)
        activePoints = undoStack.removeLast()
        return true
    }

    fun redo(): Boolean {
        if (redoStack.isEmpty()) return false
        undoStack.addLast(activePoints)
        activePoints = redoStack.removeLast()
        return true
    }

    fun clear(): Boolean {
        if (activePoints.isEmpty()) return false
        undoStack.addLast(activePoints)
        activePoints = emptyList()
        redoStack.clear()
        return true
    }

    fun canUndo(): Boolean = undoStack.isNotEmpty()
    fun canRedo(): Boolean = redoStack.isNotEmpty()
    fun currentPoints(): List<RoutePointDto> = activePoints

    companion object {
        private const val EARTH_RADIUS_KM = 6371.0

        fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2.0).pow(2.0) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2.0).pow(2.0)
            return EARTH_RADIUS_KM * 2.0 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
        }

        fun computePathDistanceKm(points: List<RoutePointDto>): Double {
            if (points.size < 2) return 0.0
            var total = 0.0
            for (i in 1 until points.size) {
                total += haversineKm(points[i - 1].lat, points[i - 1].lng, points[i].lat, points[i].lng)
            }
            return total
        }

        fun simplifyRoutePoints(points: List<RoutePointDto>, maxWaypoints: Int = 18): List<RoutePointDto> {
            if (maxWaypoints <= 0) return emptyList()
            if (points.size <= maxWaypoints) return points.toList()
            if (maxWaypoints == 1) return listOf(points.first())
            val result = ArrayList<RoutePointDto>(maxWaypoints)
            val lastIdx = points.lastIndex
            for (i in 0 until maxWaypoints) {
                val idx = ((i.toDouble() * lastIdx) / (maxWaypoints - 1)).roundToInt().coerceIn(0, lastIdx)
                result.add(points[idx])
            }
            return result
        }

        fun simplifyDouglasPeucker(
            points: List<RoutePointDto>,
            epsilonKm: Double = 0.025,
            maxWaypoints: Int = 18
        ): List<RoutePointDto> {
            if (maxWaypoints <= 0) return emptyList()
            if (points.size <= 2) {
                return if (points.size <= maxWaypoints) points.toList() else simplifyRoutePoints(points, maxWaypoints)
            }
            val keep = BooleanArray(points.size).apply { this[0] = true; this[points.lastIndex] = true }
            val stack = ArrayDeque<Pair<Int, Int>>().apply { addLast(0 to points.lastIndex) }
            while (stack.isNotEmpty()) {
                val (start, end) = stack.removeLast()
                val maxIdx = findFarthestPointIndex(points, start, end, epsilonKm)
                if (maxIdx > start) {
                    keep[maxIdx] = true
                    stack.addLast(start to maxIdx)
                    stack.addLast(maxIdx to end)
                }
            }
            val filtered = points.filterIndexed { index, _ -> keep[index] }
            return if (filtered.size > maxWaypoints) simplifyRoutePoints(filtered, maxWaypoints) else filtered
        }

        private fun findFarthestPointIndex(points: List<RoutePointDto>, start: Int, end: Int, epsilonKm: Double): Int {
            if (end - start <= 1) return -1
            var maxDist = -1.0
            var maxIdx = -1
            for (i in (start + 1) until end) {
                val dist = perpendicularDistanceKm(points[i], points[start], points[end])
                if (dist > maxDist) { maxDist = dist; maxIdx = i }
            }
            return if (maxDist > epsilonKm) maxIdx else -1
        }

        private fun perpendicularDistanceKm(p: RoutePointDto, a: RoutePointDto, b: RoutePointDto): Double {
            val cosLat = cos(Math.toRadians((a.lat + b.lat) * 0.5))
            val bx = (b.lng - a.lng) * 111.32 * cosLat
            val by = (b.lat - a.lat) * 111.32
            val lenSq = bx * bx + by * by
            if (lenSq <= 1e-12) return haversineKm(p.lat, p.lng, a.lat, a.lng)
            val px = (p.lng - a.lng) * 111.32 * cosLat
            val py = (p.lat - a.lat) * 111.32
            val t = ((px * bx + py * by) / lenSq).coerceIn(0.0, 1.0)
            val dx = px - t * bx
            val dy = py - t * by
            return sqrt(dx * dx + dy * dy)
        }

        fun shouldAutoCloseLoop(points: List<RoutePointDto>): Boolean {
            if (points.size < 4) return false
            val first = points.first(); val last = points.last()
            return computePathDistanceKm(points) >= 0.20 && haversineKm(first.lat, first.lng, last.lat, last.lng) <= 0.12
        }

        fun applyAutoCloseLoop(points: List<RoutePointDto>): Pair<List<RoutePointDto>, Boolean> {
            if (!shouldAutoCloseLoop(points)) return points.toList() to false
            val first = points.first(); val last = points.last()
            val closed = if (first.lat == last.lat && first.lng == last.lng) points.toList() else points + first
            return closed to true
        }

        fun isWithinRoadProximity(waypointDistancesMeters: List<Double>): Boolean =
            waypointDistancesMeters.isNotEmpty() &&
                waypointDistancesMeters.max() <= 250.0 &&
                waypointDistancesMeters.average() <= 120.0
    }
}
