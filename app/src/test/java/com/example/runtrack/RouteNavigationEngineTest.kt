package com.example.runtrack

import com.example.runtrack.navigation.RouteNavigationEngine
import com.example.runtrack.navigation.TurnDirection
import com.example.runtrack.network.model.dashboard.RoutePointDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

class RouteNavigationEngineTest {

    private val baseLat = 10.7700
    private val baseLng = 106.7000
    private val metersPerDegLat = 111_320.0
    private val metersPerDegLng = 111_320.0 * cos(Math.toRadians(baseLat))

    private fun buildLRoute(turnEast: Boolean, legSteps: Int = 20, stepMeters: Double = 10.0): List<RoutePointDto> {
        val points = mutableListOf<RoutePointDto>()
        val dLat = stepMeters / metersPerDegLat
        val dLng = (if (turnEast) 1.0 else -1.0) * (stepMeters / metersPerDegLng)
        for (i in 0..legSteps) {
            points.add(RoutePointDto(baseLat + i * dLat, baseLng))
        }
        val cornerLat = baseLat + legSteps * dLat
        for (j in 1..legSteps) {
            points.add(RoutePointDto(cornerLat, baseLng + j * dLng))
        }
        return points
    }

    @Test
    fun computeBearingDegrees_cardinalDirections() {
        val north = RouteNavigationEngine.computeBearingDegrees(baseLat, baseLng, baseLat + 0.01, baseLng)
        val east = RouteNavigationEngine.computeBearingDegrees(baseLat, baseLng, baseLat, baseLng + 0.01)
        val south = RouteNavigationEngine.computeBearingDegrees(baseLat + 0.01, baseLng, baseLat, baseLng)
        val west = RouteNavigationEngine.computeBearingDegrees(baseLat, baseLng + 0.01, baseLat, baseLng)

        assertEquals(0f, north, 0.5f)
        assertEquals(90f, east, 0.5f)
        assertEquals(180f, south, 0.5f)
        assertEquals(270f, west, 0.5f)
    }

    @Test
    fun signedTurnAngleDegrees_handlesNormalAndWrapAround() {
        assertEquals(90.0, RouteNavigationEngine.signedTurnAngleDegrees(0f, 90f), 0.01)
        assertEquals(-90.0, RouteNavigationEngine.signedTurnAngleDegrees(90f, 0f), 0.01)
        assertEquals(20.0, RouteNavigationEngine.signedTurnAngleDegrees(350f, 10f), 0.01)
        assertEquals(-20.0, RouteNavigationEngine.signedTurnAngleDegrees(10f, 350f), 0.01)
        assertEquals(180.0, RouteNavigationEngine.signedTurnAngleDegrees(0f, 180f), 0.01)
    }

    @Test
    fun classifyTurn_coversAllThresholds() {
        assertEquals(TurnDirection.STRAIGHT, RouteNavigationEngine.classifyTurn(0.0))
        assertEquals(TurnDirection.STRAIGHT, RouteNavigationEngine.classifyTurn(21.9))
        assertEquals(TurnDirection.STRAIGHT, RouteNavigationEngine.classifyTurn(-21.9))
        assertEquals(TurnDirection.SLIGHT_RIGHT, RouteNavigationEngine.classifyTurn(30.0))
        assertEquals(TurnDirection.SLIGHT_LEFT, RouteNavigationEngine.classifyTurn(-30.0))
        assertEquals(TurnDirection.RIGHT, RouteNavigationEngine.classifyTurn(90.0))
        assertEquals(TurnDirection.LEFT, RouteNavigationEngine.classifyTurn(-90.0))
        assertEquals(TurnDirection.SHARP_RIGHT, RouteNavigationEngine.classifyTurn(140.0))
        assertEquals(TurnDirection.SHARP_LEFT, RouteNavigationEngine.classifyTurn(-140.0))
        assertEquals(TurnDirection.U_TURN, RouteNavigationEngine.classifyTurn(170.0))
        assertEquals(TurnDirection.U_TURN, RouteNavigationEngine.classifyTurn(-170.0))
    }

    @Test
    fun formatDistanceVn_formatsMetersKilometersAndNegative() {
        assertEquals("0 m", RouteNavigationEngine.formatDistanceVn(-15.0))
        assertEquals("0 m", RouteNavigationEngine.formatDistanceVn(0.0))
        assertEquals("85 m", RouteNavigationEngine.formatDistanceVn(85.4))
        assertEquals("1.0 km", RouteNavigationEngine.formatDistanceVn(1000.0))
        assertEquals("2.4 km", RouteNavigationEngine.formatDistanceVn(2350.0))
    }

    @Test
    fun buildInstructions_detectsRightTurnAndArriveOnLRoute() {
        val route = buildLRoute(turnEast = true)
        val instructions = RouteNavigationEngine.buildInstructions(route)

        assertTrue(instructions.size >= 2)
        val rightTurn = instructions.firstOrNull { it.direction == TurnDirection.RIGHT }
        assertNotNull("Expected a RIGHT turn on North->East L route", rightTurn)
        assertEquals("Rẽ phải", rightTurn?.text)
        assertEquals("→", rightTurn?.arrowGlyph)

        val last = instructions.last()
        assertEquals(TurnDirection.ARRIVE, last.direction)
        assertEquals(route.lastIndex, last.pointIndex)
    }

    @Test
    fun buildInstructions_detectsLeftTurnAndArrive() {
        val route = buildLRoute(turnEast = false)
        val instructions = RouteNavigationEngine.buildInstructions(route)

        val leftTurn = instructions.firstOrNull { it.direction == TurnDirection.LEFT }
        assertNotNull("Expected a LEFT turn on North->West L route", leftTurn)
        assertEquals("Rẽ trái", leftTurn?.text)
        assertEquals("←", leftTurn?.arrowGlyph)
        assertEquals(TurnDirection.ARRIVE, instructions.last().direction)
        assertTrue(RouteNavigationEngine.buildInstructions(emptyList()).isEmpty())
    }

    @Test
    fun updateLocation_speaksOnceAtFarAndOnceAtNearTurnThresholds() {
        val route = buildLRoute(turnEast = true, legSteps = 20, stepMeters = 10.0)
        val engine = RouteNavigationEngine(route, "L-Route")

        val tooFar = engine.updateLocation(route[10].lat, route[10].lng, 0f, 2.0f, 1_000L)
        assertNull(tooFar.speechText)

        val farFirst = engine.updateLocation(route[13].lat, route[13].lng, 0f, 2.0f, 2_000L)
        assertNotNull("Expected far turn speech at <= 85m", farFirst.speechText)
        assertTrue(farFirst.speechText!!.contains("mét tới"))

        val farRepeat = engine.updateLocation(route[14].lat, route[14].lng, 0f, 2.0f, 3_000L)
        assertNull("Far speech must not repeat", farRepeat.speechText)

        val nearFirst = engine.updateLocation(route[18].lat, route[18].lng, 0f, 2.0f, 4_000L)
        assertNotNull("Expected near turn speech at <= 30m", nearFirst.speechText)
        assertTrue(nearFirst.speechText!!.endsWith("ngay bây giờ"))

        val nearRepeat = engine.updateLocation(route[19].lat, route[19].lng, 0f, 2.0f, 5_000L)
        assertNull("Near speech must not repeat", nearRepeat.speechText)
    }

    @Test
    fun updateLocation_offRouteTriggersAlertWith20sCooldown() {
        val route = buildLRoute(turnEast = true)
        val engine = RouteNavigationEngine(route)
        val offLat = route[5].lat
        val offLng = route[5].lng + (55.0 / metersPerDegLng)

        val first = engine.updateLocation(offLat, offLng, 90f, 2.0f, 10_000L)
        assertTrue(first.isOffRoute)
        assertTrue(first.offRouteMeters > 35.0)
        assertNotNull(first.speechText)
        assertTrue(first.speechText!!.contains("lệch tuyến"))

        val withinCooldown = engine.updateLocation(offLat, offLng, 90f, 2.0f, 25_000L)
        assertTrue(withinCooldown.isOffRoute)
        assertNull("Off-route speech must respect 20s cooldown", withinCooldown.speechText)

        val afterCooldown = engine.updateLocation(offLat, offLng, 90f, 2.0f, 30_000L)
        assertTrue(afterCooldown.isOffRoute)
        assertNotNull("Off-route speech should fire again after 20s", afterCooldown.speechText)
    }

    @Test
    fun updateLocation_marksArrivalNearEndAfterHalfwayProgress() {
        val route = buildLRoute(turnEast = true, legSteps = 20, stepMeters = 10.0)
        val engine = RouteNavigationEngine(route)

        val mid = engine.updateLocation(route[25].lat, route[25].lng, 90f, 2.5f, 1_000L)
        assertFalse(mid.hasArrived)

        val almostEnd = engine.updateLocation(route[39].lat, route[39].lng, 90f, 2.5f, 2_000L)
        assertTrue("Expected arrival within 25m after >50% progress", almostEnd.hasArrived)
        assertEquals("Bạn đã hoàn thành tuyến đường!", almostEnd.speechText)
        assertEquals("⚑", almostEnd.arrowGlyph)

        val atEndRepeat = engine.updateLocation(route.last().lat, route.last().lng, 90f, 1.0f, 3_000L)
        assertTrue(atEndRepeat.hasArrived)
        assertNull("Arrival speech must not repeat", atEndRepeat.speechText)
    }

    @Test
    fun updateLocation_recommendedBearingUsesGpsWhenMovingAndRouteWhenStopped() {
        val route = buildLRoute(turnEast = true)
        val engine = RouteNavigationEngine(route)
        val p = route[2]

        val moving = engine.updateLocation(p.lat, p.lng, 135f, 1.5f, 1_000L)
        assertEquals(135f, moving.recommendedBearing, 0.01f)

        val negativeBearing = engine.updateLocation(p.lat, p.lng, -30f, 0.8f, 2_000L)
        assertEquals(330f, negativeBearing.recommendedBearing, 0.01f)

        val stopped = engine.updateLocation(p.lat, p.lng, 135f, 0f, 3_000L)
        val diffFromNorth = RouteNavigationEngine.signedTurnAngleDegrees(0f, stopped.recommendedBearing)
        assertTrue("Stopped bearing should fall back to northbound route", kotlin.math.abs(diffFromNorth) < 2.0)
    }
}
