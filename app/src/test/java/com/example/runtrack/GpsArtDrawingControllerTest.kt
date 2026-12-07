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

    @Test
    fun appendStroke_appendsMultipleStrokesAndFiltersNearDuplicateStart() {
        val state = GpsArtDrawingState()
        assertFalse(state.appendStroke(emptyList()))
        assertTrue(state.appendStroke(sampleStroke(0.0)))
        // Duplicate start within < 5m is dropped; tail point is kept
        val nearDup = listOf(RoutePointDto(10.87201, 106.80501), RoutePointDto(10.8740, 106.8070))
        assertTrue(state.appendStroke(nearDup))
        assertEquals(3, state.currentPoints().size)
        // Far stroke (>= 5m) keeps both points
        assertTrue(state.appendStroke(sampleStroke(0.01)))
        assertEquals(5, state.currentPoints().size)
        assertFalse(state.canRedo())
    }

    @Test
    fun appendPoint_handlesSingleTapThenConnectsSecondPoint() {
        val state = GpsArtDrawingState()
        val p1 = RoutePointDto(10.8700, 106.8030)
        val p2 = RoutePointDto(10.8710, 106.8040)
        assertTrue(state.appendPoint(p1))
        assertEquals(listOf(p1), state.currentPoints())
        assertFalse(state.appendPoint(RoutePointDto(10.87001, 106.80301)))
        assertTrue(state.appendPoint(p2))
        assertEquals(listOf(p1, p2), state.currentPoints())
    }

    @Test
    fun discardLastStroke_revertsWithoutPushingToRedoStack() {
        val state = GpsArtDrawingState()
        assertFalse(state.discardLastStroke())
        state.appendStroke(sampleStroke(0.0))
        state.appendStroke(sampleStroke(0.01))
        assertTrue(state.discardLastStroke())
        assertEquals(sampleStroke(0.0), state.currentPoints())
        assertFalse(state.canRedo())
    }

    @Test
    fun simplifyDouglasPeucker_keepsSharpCornerAndDropsCollinearPoints() {
        val p0 = RoutePointDto(10.8700, 106.8030)
        val mid = RoutePointDto(10.8715, 106.8030)
        val corner = RoutePointDto(10.8730, 106.8030)
        val end = RoutePointDto(10.8730, 106.8060)
        val simplified = GpsArtDrawingState.simplifyDouglasPeucker(listOf(p0, mid, corner, end), 0.025, 18)
        assertEquals(listOf(p0, corner, end), simplified)
    }

    @Test
    fun autoCloseLoop_respectsMinLengthAndGapBoundaries() {
        val loop = listOf(
            RoutePointDto(10.8700, 106.8030), RoutePointDto(10.8720, 106.8030),
            RoutePointDto(10.8720, 106.8050), RoutePointDto(10.8700, 106.8050),
            RoutePointDto(10.8704, 106.8032)
        )
        assertTrue(GpsArtDrawingState.shouldAutoCloseLoop(loop))
        val (closed, flag) = GpsArtDrawingState.applyAutoCloseLoop(loop)
        assertTrue(flag)
        assertEquals(loop.first(), closed.last())

        val tooShort = listOf(
            RoutePointDto(10.8700, 106.8030), RoutePointDto(10.8702, 106.8030),
            RoutePointDto(10.8702, 106.8032), RoutePointDto(10.8700, 106.8032)
        )
        assertFalse(GpsArtDrawingState.shouldAutoCloseLoop(tooShort))
        val wideGap = loop.dropLast(1) + RoutePointDto(10.8720, 106.8065)
        assertFalse(GpsArtDrawingState.shouldAutoCloseLoop(wideGap))
    }

    @Test
    fun isWithinRoadProximity_enforcesEmptyMaxAndAverageLimits() {
        assertFalse(GpsArtDrawingState.isWithinRoadProximity(emptyList()))
        assertFalse(GpsArtDrawingState.isWithinRoadProximity(listOf(10.0, 250.1)))
        assertFalse(GpsArtDrawingState.isWithinRoadProximity(listOf(150.0, 150.0)))
        assertTrue(GpsArtDrawingState.isWithinRoadProximity(listOf(120.0, 120.0)))
        assertTrue(GpsArtDrawingState.isWithinRoadProximity(listOf(250.0, 0.0, 0.0)))
    }
}
