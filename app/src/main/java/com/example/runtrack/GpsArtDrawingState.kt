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
            val rLat1 = Math.toRadians(lat1)
            val rLat2 = Math.toRadians(lat2)
            val a = sin(dLat / 2.0).pow(2.0) +
                cos(rLat1) * cos(rLat2) * sin(dLon / 2.0).pow(2.0)
            val c = 2.0 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
            return EARTH_RADIUS_KM * c
        }

        fun computePathDistanceKm(points: List<RoutePointDto>): Double {
            if (points.size < 2) return 0.0
            var total = 0.0
            for (i in 1 until points.size) {
                val prev = points[i - 1]
                val curr = points[i]
                total += haversineKm(prev.lat, prev.lng, curr.lat, curr.lng)
            }
            return total
        }

        fun simplifyRoutePoints(
            points: List<RoutePointDto>,
            maxWaypoints: Int = 18
        ): List<RoutePointDto> {
            if (maxWaypoints <= 0) return emptyList()
            if (points.size <= maxWaypoints) return points.toList()
            if (maxWaypoints == 1) return listOf(points.first())
            val result = ArrayList<RoutePointDto>(maxWaypoints)
            val lastIdx = points.lastIndex
            for (i in 0 until maxWaypoints) {
                val idx = ((i.toDouble() * lastIdx) / (maxWaypoints - 1))
                    .roundToInt()
                    .coerceIn(0, lastIdx)
                result.add(points[idx])
            }
            return result
        }
    }
}
