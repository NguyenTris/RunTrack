package com.example.runtrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapGestureMathTest {

    @Test
    fun computeTwoFingerSpan_andMidpoint_handlesNormalAndInvalidInputs() {
        val span = MapGestureMath.computeTwoFingerSpan(0f, 0f, 30f, 40f)
        assertEquals(50f, span, 0.001f)

        val (midX, midY) = MapGestureMath.computeMidpoint(10f, 20f, 50f, 60f)
        assertEquals(30f, midX, 0.001f)
        assertEquals(40f, midY, 0.001f)

        assertEquals(0f, MapGestureMath.computeTwoFingerSpan(Float.NaN, 0f, 10f, 10f), 0.001f)
        assertEquals(0f to 0f, MapGestureMath.computeMidpoint(Float.POSITIVE_INFINITY, 0f, 10f, 10f))
    }

    @Test
    fun computeZoomDelta_returnsLog2RatioAndClampsExtremes() {
        assertEquals(1.0f, MapGestureMath.computeZoomDelta(100f, 200f), 0.001f)
        assertEquals(-1.0f, MapGestureMath.computeZoomDelta(200f, 100f), 0.001f)
        assertEquals(1.5f, MapGestureMath.computeZoomDelta(20f, 2000f), 0.001f)
        assertEquals(-1.5f, MapGestureMath.computeZoomDelta(2000f, 20f), 0.001f)
        assertEquals(0f, MapGestureMath.computeZoomDelta(5f, 100f), 0.001f)
        assertEquals(0f, MapGestureMath.computeZoomDelta(100f, Float.NaN), 0.001f)
    }

    @Test
    fun computePanScrollDelta_invertsFingerMotionForCameraScroll() {
        val (dx, dy) = MapGestureMath.computePanScrollDelta(100f, 200f, 140f, 170f)
        assertEquals(-40f, dx, 0.001f)
        assertEquals(30f, dy, 0.001f)

        val invalid = MapGestureMath.computePanScrollDelta(Float.NaN, 10f, 20f, 30f)
        assertTrue(invalid.first == 0f && invalid.second == 0f)
    }
}
