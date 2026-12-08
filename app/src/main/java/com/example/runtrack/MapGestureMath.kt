package com.example.runtrack

import kotlin.math.hypot
import kotlin.math.ln

object MapGestureMath {

    private const val MIN_SPAN_PX = 10f
    private const val MAX_ZOOM_STEP = 1.5f

    fun computeTwoFingerSpan(x0: Float, y0: Float, x1: Float, y1: Float): Float {
        if (!x0.isFinite() || !y0.isFinite() || !x1.isFinite() || !y1.isFinite()) return 0f
        return hypot(x1 - x0, y1 - y0)
    }

    fun computeMidpoint(x0: Float, y0: Float, x1: Float, y1: Float): Pair<Float, Float> {
        if (!x0.isFinite() || !y0.isFinite() || !x1.isFinite() || !y1.isFinite()) return 0f to 0f
        return ((x0 + x1) * 0.5f) to ((y0 + y1) * 0.5f)
    }

    fun computeZoomDelta(prevSpan: Float, currSpan: Float): Float {
        if (!prevSpan.isFinite() || !currSpan.isFinite()) return 0f
        if (prevSpan < MIN_SPAN_PX || currSpan < MIN_SPAN_PX) return 0f
        val delta = (ln(currSpan.toDouble() / prevSpan.toDouble()) / ln(2.0)).toFloat()
        if (!delta.isFinite()) return 0f
        return delta.coerceIn(-MAX_ZOOM_STEP, MAX_ZOOM_STEP)
    }

    fun computePanScrollDelta(
        prevMidX: Float,
        prevMidY: Float,
        currMidX: Float,
        currMidY: Float
    ): Pair<Float, Float> {
        if (!prevMidX.isFinite() || !prevMidY.isFinite() || !currMidX.isFinite() || !currMidY.isFinite()) {
            return 0f to 0f
        }
        return (prevMidX - currMidX) to (prevMidY - currMidY)
    }
}
