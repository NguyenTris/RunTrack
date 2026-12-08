package com.example.runtrack

import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class GpsFix(
    val lat: Double,
    val lng: Double,
    val accuracyMeters: Float,
    val timeMs: Long,
    val speedMps: Float = 0f,
    val hasSpeed: Boolean = false,
    val provider: String = GpsTrackFilter.PROVIDER_GPS
)

enum class GpsRejectReason {
    NONE,
    INVALID_PROVIDER,
    INVALID_COORDINATE,
    LOW_ACCURACY,
    STALE_TIMESTAMP,
    TELEPORT_SPIKE,
    BELOW_DEADBAND
}

enum class AutoPauseAction {
    NONE,
    PAUSE,
    RESUME
}

data class GpsFilterResult(
    val acceptedForTrack: Boolean,
    val validForNavigation: Boolean,
    val distanceDeltaMeters: Double,
    val rejectReason: GpsRejectReason,
    val autoPauseAction: AutoPauseAction
)

class GpsTrackFilter(initialAccuracyMode: String = MODE_BALANCED) {

    companion object {
        const val PROVIDER_GPS = "gps"
        const val PROVIDER_NETWORK = "network"

        const val MODE_HIGH_PRECISION = "HIGH_PRECISION_ART"
        const val MODE_BALANCED = "BALANCED_STREET"
        const val MODE_BATTERY_SAVER = "BATTERY_SAVER"

        const val MAX_ACCURACY_HIGH_PRECISION = 15.0f
        const val MAX_ACCURACY_BALANCED = 20.0f
        const val MAX_ACCURACY_BATTERY_SAVER = 25.0f

        const val MIN_DEADBAND_METERS = 3.0
        const val ACCURACY_DEADBAND_FACTOR = 0.65
        const val MAX_RUNNING_SPEED_MPS = 11.5
        const val TELEPORT_DISTANCE_METERS = 35.0
        const val TELEPORT_MAX_WINDOW_SEC = 3.0

        const val AUTO_PAUSE_SPEED_KMH = 1.0f
        const val AUTO_RESUME_SPEED_KMH = 1.5f
        private const val REQUIRED_RESUME_FIXES_WITHOUT_SPEED = 2
        private const val EARTH_RADIUS_METERS = 6371000.0

        fun isAllowedProvider(provider: String): Boolean {
            val normalized = provider.trim().lowercase(Locale.US)
            return normalized == PROVIDER_GPS || normalized.isEmpty()
        }

        fun maxAccuracyMetersForMode(mode: String): Float = when (mode.trim().uppercase(Locale.US)) {
            MODE_HIGH_PRECISION -> MAX_ACCURACY_HIGH_PRECISION
            MODE_BATTERY_SAVER -> MAX_ACCURACY_BATTERY_SAVER
            else -> MAX_ACCURACY_BALANCED
        }

        fun computeDynamicDeadbandMeters(accuracyMeters: Float): Double {
            val safeAcc = if (accuracyMeters.isFinite() && accuracyMeters > 0f) accuracyMeters.toDouble() else 0.0
            return max(MIN_DEADBAND_METERS, safeAcc * ACCURACY_DEADBAND_FACTOR)
        }

        fun isTeleportSpike(distDeltaMeters: Double, timeDeltaSec: Double): Boolean {
            val speedMs = when {
                timeDeltaSec > 0.0 -> distDeltaMeters / timeDeltaSec
                distDeltaMeters > 0.0 -> Double.POSITIVE_INFINITY
                else -> 0.0
            }
            return speedMs > MAX_RUNNING_SPEED_MPS ||
                (distDeltaMeters > TELEPORT_DISTANCE_METERS && timeDeltaSec <= TELEPORT_MAX_WINDOW_SEC)
        }

        fun haversineMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
            val dLat = Math.toRadians(lat2 - lat1)
            val dLng = Math.toRadians(lng2 - lng1)
            val a = sin(dLat / 2.0).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2.0).pow(2)
            return 2.0 * EARTH_RADIUS_METERS * asin(sqrt(a.coerceIn(0.0, 1.0)))
        }
    }

    private var accuracyMode: String = initialAccuracyMode
    private var lastRecordedFix: GpsFix? = null
    private var lastValidGpsFix: GpsFix? = null
    private var consecutiveResumeFixes: Int = 0

    fun updateAccuracyMode(mode: String) {
        accuracyMode = mode
    }

    fun reset() {
        lastRecordedFix = null
        lastValidGpsFix = null
        consecutiveResumeFixes = 0
    }

    fun commitRecordedFix(fix: GpsFix) {
        lastRecordedFix = fix
    }

    fun evaluate(
        fix: GpsFix,
        currentlyAutoPaused: Boolean = false,
        commitRecordedPoint: Boolean = true
    ): GpsFilterResult {
        val basicReject = validateBasicFix(fix)
        if (basicReject != GpsRejectReason.NONE) {
            return rejected(basicReject, validForNavigation = false)
        }

        val prevValid = lastValidGpsFix
        if (prevValid != null) {
            val navTimeSec = (fix.timeMs - prevValid.timeMs) / 1000.0
            if (navTimeSec < 0.0) return rejected(GpsRejectReason.STALE_TIMESTAMP, validForNavigation = false)
            val navDist = haversineMeters(prevValid.lat, prevValid.lng, fix.lat, fix.lng)
            if (isTeleportSpike(navDist, navTimeSec)) {
                return rejected(GpsRejectReason.TELEPORT_SPIKE, validForNavigation = false)
            }
        }

        val autoPauseAction = evaluateAutoPause(fix, prevValid, currentlyAutoPaused)
        lastValidGpsFix = fix
        return evaluateTrackPoint(fix, autoPauseAction, commitRecordedPoint)
    }

    private fun validateBasicFix(fix: GpsFix): GpsRejectReason {
        if (!isAllowedProvider(fix.provider)) return GpsRejectReason.INVALID_PROVIDER
        val validCoords = fix.lat.isFinite() && fix.lng.isFinite() &&
            fix.lat in -90.0..90.0 && fix.lng in -180.0..180.0
        if (!validCoords) return GpsRejectReason.INVALID_COORDINATE
        val maxAcc = maxAccuracyMetersForMode(accuracyMode)
        if (!fix.accuracyMeters.isFinite() || fix.accuracyMeters < 0f || fix.accuracyMeters > maxAcc) {
            return GpsRejectReason.LOW_ACCURACY
        }
        return GpsRejectReason.NONE
    }

    private fun evaluateTrackPoint(
        fix: GpsFix,
        autoPauseAction: AutoPauseAction,
        commitRecordedPoint: Boolean
    ): GpsFilterResult {
        val prevRecorded = lastRecordedFix
        if (prevRecorded == null) {
            if (commitRecordedPoint) lastRecordedFix = fix
            return GpsFilterResult(true, true, 0.0, GpsRejectReason.NONE, autoPauseAction)
        }

        val timeDeltaSec = (fix.timeMs - prevRecorded.timeMs) / 1000.0
        if (timeDeltaSec < 0.0) {
            return GpsFilterResult(false, true, 0.0, GpsRejectReason.STALE_TIMESTAMP, autoPauseAction)
        }

        val distDelta = haversineMeters(prevRecorded.lat, prevRecorded.lng, fix.lat, fix.lng)
        if (isTeleportSpike(distDelta, timeDeltaSec)) {
            return GpsFilterResult(false, false, 0.0, GpsRejectReason.TELEPORT_SPIKE, AutoPauseAction.NONE)
        }

        val deadband = computeDynamicDeadbandMeters(fix.accuracyMeters)
        if (distDelta < deadband) {
            return GpsFilterResult(false, true, 0.0, GpsRejectReason.BELOW_DEADBAND, autoPauseAction)
        }

        if (commitRecordedPoint) lastRecordedFix = fix
        return GpsFilterResult(true, true, distDelta, GpsRejectReason.NONE, autoPauseAction)
    }

    private fun evaluateAutoPause(
        fix: GpsFix,
        prevValid: GpsFix?,
        currentlyAutoPaused: Boolean
    ): AutoPauseAction {
        if (fix.hasSpeed) {
            if (!fix.speedMps.isFinite() || fix.speedMps < 0f || fix.speedMps > MAX_RUNNING_SPEED_MPS) {
                return AutoPauseAction.NONE
            }
            val speedKmh = fix.speedMps * 3.6f
            consecutiveResumeFixes = 0
            return when {
                speedKmh < AUTO_PAUSE_SPEED_KMH && !currentlyAutoPaused -> AutoPauseAction.PAUSE
                speedKmh >= AUTO_RESUME_SPEED_KMH && currentlyAutoPaused -> AutoPauseAction.RESUME
                else -> AutoPauseAction.NONE
            }
        }
        return evaluateDerivedAutoPause(fix, prevValid, currentlyAutoPaused)
    }

    private fun evaluateDerivedAutoPause(
        fix: GpsFix,
        prevValid: GpsFix?,
        currentlyAutoPaused: Boolean
    ): AutoPauseAction {
        if (prevValid == null || fix.timeMs <= prevValid.timeMs) return AutoPauseAction.NONE
        val dist = haversineMeters(prevValid.lat, prevValid.lng, fix.lat, fix.lng)
        val dtSec = (fix.timeMs - prevValid.timeMs) / 1000.0
        val deadband = computeDynamicDeadbandMeters(fix.accuracyMeters)
        val speedKmh = if (dist >= deadband && dtSec > 0.0) (dist / dtSec * 3.6).toFloat() else 0f

        if (!currentlyAutoPaused) {
            consecutiveResumeFixes = 0
            return if (speedKmh < AUTO_PAUSE_SPEED_KMH) AutoPauseAction.PAUSE else AutoPauseAction.NONE
        }
        if (speedKmh >= AUTO_RESUME_SPEED_KMH) {
            consecutiveResumeFixes += 1
            if (consecutiveResumeFixes >= REQUIRED_RESUME_FIXES_WITHOUT_SPEED) {
                consecutiveResumeFixes = 0
                return AutoPauseAction.RESUME
            }
        } else {
            consecutiveResumeFixes = 0
        }
        return AutoPauseAction.NONE
    }

    private fun rejected(reason: GpsRejectReason, validForNavigation: Boolean): GpsFilterResult =
        GpsFilterResult(false, validForNavigation, 0.0, reason, AutoPauseAction.NONE)
}
