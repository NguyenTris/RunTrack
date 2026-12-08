package com.example.runtrack.navigation

import com.example.runtrack.GpsArtDrawingState
import com.example.runtrack.network.model.dashboard.RoutePointDto
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

enum class TurnDirection {
    STRAIGHT, SLIGHT_LEFT, LEFT, SHARP_LEFT, SLIGHT_RIGHT, RIGHT, SHARP_RIGHT, U_TURN, ARRIVE
}

data class TurnInstruction(
    val pointIndex: Int,
    val distanceFromStartM: Double,
    val direction: TurnDirection,
    val text: String,
    val arrowGlyph: String
)

data class NavigationUpdate(
    val instructionText: String,
    val speechText: String?,
    val arrowGlyph: String,
    val distanceToNextM: Double,
    val remainingRouteM: Double,
    val isOffRoute: Boolean,
    val offRouteMeters: Double,
    val recommendedBearing: Float,
    val closestPointIndex: Int,
    val hasArrived: Boolean
)

class RouteNavigationEngine(
    private val routePoints: List<RoutePointDto>,
    private val routeName: String? = null
) {

    private val cumulativeMeters: DoubleArray = computeCumulativeMeters(routePoints)

    val totalRouteMeters: Double = cumulativeMeters.lastOrNull() ?: 0.0
    val instructions: List<TurnInstruction> = buildInstructions(routePoints)

    private var lastProgressIndex: Int = 0
    private var wasOffRoute: Boolean = false
    private var lastOffRouteSpeechMs: Long = Long.MIN_VALUE
    private val spokenFarTurnIndices = mutableSetOf<Int>()
    private val spokenNearTurnIndices = mutableSetOf<Int>()
    private var hasSpokenArrival: Boolean = false

    fun initialBannerUpdate(): NavigationUpdate {
        if (routePoints.isEmpty()) {
            return NavigationUpdate("Chưa có tuyến đường", null, "↑", 0.0, 0.0, false, 0.0, 0f, 0, false)
        }
        val firstTurn = instructions.firstOrNull()
        val bearing = computeLookaheadBearing(routePoints[0].lat, routePoints[0].lng, 0)
        return NavigationUpdate(
            firstTurn?.text ?: "Đi thẳng theo tuyến", null, firstTurn?.arrowGlyph ?: "↑",
            firstTurn?.distanceFromStartM ?: totalRouteMeters, totalRouteMeters,
            false, 0.0, bearing, 0, false
        )
    }

    fun updateLocation(
        lat: Double,
        lon: Double,
        gpsBearing: Float?,
        speedMps: Float,
        nowMs: Long = System.currentTimeMillis()
    ): NavigationUpdate {
        if (routePoints.isEmpty()) return initialBannerUpdate()

        val (closestIdx, offRouteM) = findClosestPoint(lat, lon)
        lastProgressIndex = closestIdx
        val progressedM = cumulativeMeters[closestIdx]
        val remainingM = (totalRouteMeters - progressedM).coerceAtLeast(0.0)
        val bearing = resolveBearing(lat, lon, closestIdx, gpsBearing, speedMps)
        val nextTurn = findNextInstruction(closestIdx)
        val distToNextM = nextTurn?.let { (it.distanceFromStartM - progressedM).coerceAtLeast(0.0) } ?: remainingM

        if (offRouteM > OFF_ROUTE_THRESHOLD_M) {
            return buildOffRouteUpdate(offRouteM, distToNextM, remainingM, bearing, closestIdx, nowMs)
        }
        wasOffRoute = false

        val progressedEnough = totalRouteMeters < SHORT_ROUTE_THRESHOLD_M || progressedM > totalRouteMeters * 0.5
        if (remainingM <= ARRIVAL_THRESHOLD_M && progressedEnough) {
            return buildArrivalUpdate(offRouteM, remainingM, bearing, closestIdx)
        }

        val speech = nextTurn?.let { resolveTurnSpeech(it, distToNextM) }
        return NavigationUpdate(
            nextTurn?.text ?: "Đi thẳng theo tuyến", speech, nextTurn?.arrowGlyph ?: "↑",
            distToNextM, remainingM, false, offRouteM, bearing, closestIdx, false
        )
    }

    private fun buildOffRouteUpdate(
        offRouteM: Double, distToNextM: Double, remainingM: Double,
        bearing: Float, closestIdx: Int, nowMs: Long
    ): NavigationUpdate {
        val shouldSpeak = !wasOffRoute || (nowMs - lastOffRouteSpeechMs) >= OFF_ROUTE_SPEECH_COOLDOWN_MS
        val speech = if (shouldSpeak) {
            lastOffRouteSpeechMs = nowMs
            "Bạn đang lệch tuyến ${offRouteM.toInt()} mét, vui lòng quay lại lộ trình"
        } else null
        wasOffRoute = true
        return NavigationUpdate(
            "Lệch tuyến ${offRouteM.toInt()} m — Quay lại lộ trình", speech, "↺",
            distToNextM, remainingM, true, offRouteM, bearing, closestIdx, false
        )
    }

    private fun buildArrivalUpdate(
        offRouteM: Double, remainingM: Double, bearing: Float, closestIdx: Int
    ): NavigationUpdate {
        val speech = if (!hasSpokenArrival) {
            hasSpokenArrival = true
            "Bạn đã hoàn thành tuyến đường!"
        } else null
        return NavigationUpdate(
            "Bạn đã về đích!", speech, "⚑", 0.0, remainingM, false, offRouteM, bearing, closestIdx, true
        )
    }

    private fun resolveTurnSpeech(next: TurnInstruction, distanceToNextM: Double): String? = when {
        distanceToNextM <= NEAR_SPEECH_M ->
            if (spokenNearTurnIndices.add(next.pointIndex)) "${next.text} ngay bây giờ" else null
        distanceToNextM <= FAR_SPEECH_M ->
            if (spokenFarTurnIndices.add(next.pointIndex)) {
                "Trong ${roundTo10(distanceToNextM)} mét tới, ${next.text.lowercase(VIETNAMESE_LOCALE)}"
            } else {
                null
            }
        else -> null
    }

    private fun findClosestPoint(lat: Double, lon: Double): Pair<Int, Double> {
        val forwardEnd = findForwardWindowEnd(lastProgressIndex)
        val localBest = scanClosestInRange(lat, lon, lastProgressIndex, forwardEnd)
        if (localBest.second <= GLOBAL_RESCAN_THRESHOLD_M) return localBest
        return scanClosestInRange(lat, lon, 0, routePoints.lastIndex)
    }

    private fun findForwardWindowEnd(startIndex: Int): Int {
        val baseDist = cumulativeMeters[startIndex]
        var idx = startIndex
        while (idx < routePoints.lastIndex) {
            val enoughPts = (idx - startIndex) >= FORWARD_MIN_POINTS
            val enoughDist = (cumulativeMeters[idx] - baseDist) >= FORWARD_WINDOW_METERS
            if (enoughPts && enoughDist) break
            idx++
        }
        return idx
    }

    private fun scanClosestInRange(lat: Double, lon: Double, start: Int, end: Int): Pair<Int, Double> {
        var bestIdx = start
        var bestDist = Double.MAX_VALUE
        for (i in start..end) {
            val d = distanceMeters(lat, lon, routePoints[i].lat, routePoints[i].lng)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return bestIdx to bestDist
    }

    private fun findNextInstruction(closestIdx: Int): TurnInstruction? =
        instructions.firstOrNull { it.pointIndex > closestIdx } ?: instructions.lastOrNull()

    private fun resolveBearing(
        lat: Double,
        lon: Double,
        closestIdx: Int,
        gpsBearing: Float?,
        speedMps: Float
    ): Float {
        if (gpsBearing != null && speedMps >= MIN_GPS_BEARING_SPEED_MPS) {
            return ((gpsBearing % 360f) + 360f) % 360f
        }
        return computeLookaheadBearing(lat, lon, closestIdx)
    }

    private fun computeLookaheadBearing(lat: Double, lon: Double, fromIndex: Int): Float {
        if (routePoints.size < 2) return 0f
        val startDist = cumulativeMeters[fromIndex]
        var targetIdx = (fromIndex + 1).coerceAtMost(routePoints.lastIndex)
        while (targetIdx < routePoints.lastIndex && (cumulativeMeters[targetIdx] - startDist) < LOOKAHEAD_BEARING_M) {
            targetIdx++
        }
        val target = routePoints[targetIdx]
        return computeBearingDegrees(lat, lon, target.lat, target.lng)
    }

    companion object {
        private const val OFF_ROUTE_THRESHOLD_M = 35.0
        private const val GLOBAL_RESCAN_THRESHOLD_M = 60.0
        private const val OFF_ROUTE_SPEECH_COOLDOWN_MS = 20_000L
        private const val ARRIVAL_THRESHOLD_M = 25.0
        private const val SHORT_ROUTE_THRESHOLD_M = 80.0
        private const val FAR_SPEECH_M = 85.0
        private const val NEAR_SPEECH_M = 30.0
        private const val MIN_GPS_BEARING_SPEED_MPS = 0.8f
        private const val LOOKAHEAD_BEARING_M = 20.0
        private const val TURN_WINDOW_M = 15.0
        private const val TURN_MERGE_DISTANCE_M = 25.0
        private const val FORWARD_MIN_POINTS = 25
        private const val FORWARD_WINDOW_METERS = 200.0
        private val VIETNAMESE_LOCALE = Locale("vi", "VN")

        fun computeBearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
            val phi1 = Math.toRadians(lat1)
            val phi2 = Math.toRadians(lat2)
            val dLon = Math.toRadians(lon2 - lon1)
            val y = sin(dLon) * cos(phi2)
            val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
            return (((Math.toDegrees(atan2(y, x)) + 360.0) % 360.0)).toFloat()
        }

        fun signedTurnAngleDegrees(bearing1: Float, bearing2: Float): Double {
            var diff = (bearing2 - bearing1).toDouble() % 360.0
            if (diff > 180.0) diff -= 360.0
            if (diff < -180.0) diff += 360.0
            return diff
        }

        fun classifyTurn(angleDeg: Double): TurnDirection {
            val absAngle = abs(angleDeg)
            if (absAngle < 22.0) return TurnDirection.STRAIGHT
            if (absAngle > 160.0) return TurnDirection.U_TURN
            return if (angleDeg > 0.0) {
                when {
                    absAngle < 50.0 -> TurnDirection.SLIGHT_RIGHT
                    absAngle < 125.0 -> TurnDirection.RIGHT
                    else -> TurnDirection.SHARP_RIGHT
                }
            } else {
                when {
                    absAngle < 50.0 -> TurnDirection.SLIGHT_LEFT
                    absAngle < 125.0 -> TurnDirection.LEFT
                    else -> TurnDirection.SHARP_LEFT
                }
            }
        }

        fun buildInstructions(points: List<RoutePointDto>): List<TurnInstruction> {
            if (points.size < 2) return emptyList()
            val cumMeters = computeCumulativeMeters(points)
            val result = mutableListOf<TurnInstruction>()
            var lastTurnAngleAbs = 0.0

            for (i in 1 until points.lastIndex) {
                val prevIdx = findBackwardIndex(cumMeters, i, TURN_WINDOW_M)
                val nextIdx = findForwardIndex(cumMeters, i, TURN_WINDOW_M)
                if (prevIdx == i || nextIdx == i) continue

                val b1 = computeBearingDegrees(points[prevIdx].lat, points[prevIdx].lng, points[i].lat, points[i].lng)
                val b2 = computeBearingDegrees(points[i].lat, points[i].lng, points[nextIdx].lat, points[nextIdx].lng)
                val angle = signedTurnAngleDegrees(b1, b2)
                val dir = classifyTurn(angle)
                if (dir == TurnDirection.STRAIGHT) continue

                val (label, glyph) = labelAndGlyph(dir)
                val candidate = TurnInstruction(i, cumMeters[i], dir, label, glyph)
                val last = result.lastOrNull()
                if (last != null && (cumMeters[i] - last.distanceFromStartM) < TURN_MERGE_DISTANCE_M) {
                    if (abs(angle) > lastTurnAngleAbs) {
                        result[result.lastIndex] = candidate
                        lastTurnAngleAbs = abs(angle)
                    }
                } else {
                    result.add(candidate)
                    lastTurnAngleAbs = abs(angle)
                }
            }

            result.add(TurnInstruction(points.lastIndex, cumMeters.last(), TurnDirection.ARRIVE, "Về đích", "⚑"))
            return result
        }

        fun formatDistanceVn(meters: Double): String {
            val safe = meters.coerceAtLeast(0.0)
            return if (safe < 1000.0) "${safe.roundToInt()} m" else String.format(Locale.US, "%.1f km", safe / 1000.0)
        }

        private fun computeCumulativeMeters(points: List<RoutePointDto>): DoubleArray {
            val result = DoubleArray(points.size)
            for (i in 1 until points.size) {
                result[i] = result[i - 1] + distanceMeters(points[i - 1].lat, points[i - 1].lng, points[i].lat, points[i].lng)
            }
            return result
        }

        private fun findBackwardIndex(cumMeters: DoubleArray, index: Int, minMeters: Double): Int {
            var i = index - 1
            while (i > 0 && (cumMeters[index] - cumMeters[i]) < minMeters) i--
            return i
        }

        private fun findForwardIndex(cumMeters: DoubleArray, index: Int, minMeters: Double): Int {
            var i = index + 1
            while (i < cumMeters.lastIndex && (cumMeters[i] - cumMeters[index]) < minMeters) i++
            return i
        }

        private fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double =
            GpsArtDrawingState.haversineKm(lat1, lon1, lat2, lon2) * 1000.0

        private fun roundTo10(meters: Double): Int = ((meters / 10.0).roundToInt() * 10).coerceAtLeast(10)

        private fun labelAndGlyph(direction: TurnDirection): Pair<String, String> = when (direction) {
            TurnDirection.STRAIGHT -> "Đi thẳng" to "↑"
            TurnDirection.SLIGHT_LEFT -> "Chếch trái" to "↖"
            TurnDirection.LEFT -> "Rẽ trái" to "←"
            TurnDirection.SHARP_LEFT -> "Rẽ gắt trái" to "↙"
            TurnDirection.SLIGHT_RIGHT -> "Chếch phải" to "↗"
            TurnDirection.RIGHT -> "Rẽ phải" to "→"
            TurnDirection.SHARP_RIGHT -> "Rẽ gắt phải" to "↘"
            TurnDirection.U_TURN -> "Quay đầu" to "↺"
            TurnDirection.ARRIVE -> "Về đích" to "⚑"
        }
    }
}
