package com.example.runtrack

import com.example.runtrack.network.model.dashboard.RoutePointDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class GpsArtDrawingControllerTest {

    private fun sampleStroke(offset: Double): List<RoutePointDto> = listOf(
        RoutePointDto(10.8700 + offset, 106.8030),
        RoutePointDto(10.8720 + offset, 106.8050)
    )

    @Test
    fun initialState_isEmptyWithDisabledUndoRedo() {
        val state = GpsArtDrawingState()
        assertFalse(state.canUndo())
        assertFalse(state.canRedo())
        assertTrue(state.currentPoints().isEmpty())
        assertFalse(state.undo())
        assertFalse(state.redo())
        assertFalse(state.clear())
    }

    @Test
    fun pushStroke_ignoresSinglePointAndResetsRedoOnValidPush() {
        val state = GpsArtDrawingState()
        state.pushStroke(emptyList())
        state.pushStroke(listOf(RoutePointDto(10.87, 106.80)))
        assertFalse(state.canUndo())
        assertTrue(state.currentPoints().isEmpty())

        val first = sampleStroke(0.0)
        val second = sampleStroke(0.01)
        state.pushStroke(first)
        state.pushStroke(second)
        assertTrue(state.undo())
        assertTrue(state.canRedo())

        val third = sampleStroke(0.02)
        state.pushStroke(third)
        assertFalse(state.canRedo())
        assertEquals(third, state.currentPoints())
    }

    @Test
    fun undoAndRedo_supportMultipleStepsAndReturnFalseWhenEmpty() {
        val state = GpsArtDrawingState()
        val s1 = sampleStroke(0.0)
        val s2 = sampleStroke(0.01)
        val s3 = sampleStroke(0.02)
        state.pushStroke(s1)
        state.pushStroke(s2)
        state.pushStroke(s3)

        assertTrue(state.undo())
        assertEquals(s2, state.currentPoints())
        assertTrue(state.undo())
        assertEquals(s1, state.currentPoints())
        assertTrue(state.undo())
        assertTrue(state.currentPoints().isEmpty())
        assertFalse(state.undo())

        assertTrue(state.redo())
        assertEquals(s1, state.currentPoints())
        assertTrue(state.redo())
        assertEquals(s2, state.currentPoints())
        assertTrue(state.redo())
        assertEquals(s3, state.currentPoints())
        assertFalse(state.redo())
    }

    @Test
    fun clear_savesSnapshotToUndoStackAndAllowsRestore() {
        val state = GpsArtDrawingState()
        assertFalse(state.clear())

        val stroke = sampleStroke(0.0)
        state.pushStroke(stroke)
        assertTrue(state.clear())
        assertTrue(state.currentPoints().isEmpty())
        assertTrue(state.canUndo())
        assertFalse(state.canRedo())
        assertFalse(state.clear())

        assertTrue(state.undo())
        assertEquals(stroke, state.currentPoints())
        assertTrue(state.canRedo())
    }

    @Test
    fun computePathDistanceKm_handlesEmptySingleAndRealCoordinates() {
        assertEquals(0.0, GpsArtDrawingState.computePathDistanceKm(emptyList()), 1e-6)
        val single = listOf(RoutePointDto(10.8700, 106.8030))
        assertEquals(0.0, GpsArtDrawingState.computePathDistanceKm(single), 1e-6)

        val p1 = RoutePointDto(10.8700, 106.8030)
        val p2 = RoutePointDto(10.8790, 106.8030)
        val dist = GpsArtDrawingState.computePathDistanceKm(listOf(p1, p2))
        // ~0.009 deg latitude ~= 1.00075 km
        assertTrue("Expected ~1.00 km, got $dist", abs(dist - 1.00075) < 0.02)
    }

    @Test
    fun simplifyRoutePoints_handlesEdgeCasesAndPreservesEndpoints() {
        val pts = (0 until 50).map { RoutePointDto(10.80 + it * 0.001, 106.80 + it * 0.001) }

        assertTrue(GpsArtDrawingState.simplifyRoutePoints(pts, 0).isEmpty())
        assertTrue(GpsArtDrawingState.simplifyRoutePoints(pts, -3).isEmpty())

        val small = pts.take(5)
        assertEquals(small, GpsArtDrawingState.simplifyRoutePoints(small, 10))

        val single = GpsArtDrawingState.simplifyRoutePoints(pts, 1)
        assertEquals(listOf(pts.first()), single)

        val reduced = GpsArtDrawingState.simplifyRoutePoints(pts, 18)
        assertEquals(18, reduced.size)
        assertEquals(pts.first(), reduced.first())
        assertEquals(pts.last(), reduced.last())
    }
}
