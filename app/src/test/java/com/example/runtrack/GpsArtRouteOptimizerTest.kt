package com.example.runtrack

import com.example.runtrack.network.model.community.MatchDrawingRequest
import com.example.runtrack.network.model.community.MatchDrawingResponse
import com.example.runtrack.network.model.dashboard.RoutePointDto
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class GpsArtRouteOptimizerTest {

    private fun buildOsrmRoute(
        distanceMeters: Double,
        steps: List<Triple<String, String, Double>>,
        maneuverType: String = "turn"
    ): JsonObject {
        val stepsArray = JsonArray()
        for ((name, ref, dist) in steps) {
            val maneuver = JsonObject().apply { addProperty("type", maneuverType) }
            val step = JsonObject().apply {
                addProperty("name", name)
                addProperty("ref", ref)
                addProperty("distance", dist)
                add("maneuver", maneuver)
            }
            stepsArray.add(step)
        }
        val leg = JsonObject().apply { add("steps", stepsArray) }
        val legs = JsonArray().apply { add(leg) }
        return JsonObject().apply {
            addProperty("distance", distanceMeters)
            add("legs", legs)
        }
    }

    @Test
    fun preserveRoadGeometry_keepsCornersDropsCollinearAndHandlesEdgeCases() {
        assertTrue(GpsArtRouteOptimizer.preserveRoadGeometry(emptyList()).isEmpty())
        val single = listOf(RoutePointDto(10.87, 106.803))
        assertEquals(single, GpsArtRouteOptimizer.preserveRoadGeometry(single))
        val pair = listOf(RoutePointDto(10.87, 106.803), RoutePointDto(10.872, 106.803))
        assertEquals(pair, GpsArtRouteOptimizer.preserveRoadGeometry(pair))

        val cornerRoute = listOf(
            RoutePointDto(10.8700, 106.8030),
            RoutePointDto(10.8700, 106.8030),
            RoutePointDto(10.8710, 106.8030),
            RoutePointDto(10.8720, 106.8030),
            RoutePointDto(10.8720, 106.8040),
            RoutePointDto(10.8720, 106.8050)
        )
        val preserved = GpsArtRouteOptimizer.preserveRoadGeometry(cornerRoute, toleranceMeters = 1.5)
        assertEquals(3, preserved.size)
        assertEquals(RoutePointDto(10.8700, 106.8030), preserved[0])
        assertEquals(RoutePointDto(10.8720, 106.8030), preserved[1])
        assertEquals(RoutePointDto(10.8720, 106.8050), preserved[2])
    }

    @Test
    fun pruneRedundantSegments_removesSpurAndKeepsCleanRoute() {
        val shortList = listOf(
            RoutePointDto(10.8700, 106.8030),
            RoutePointDto(10.8710, 106.8030),
            RoutePointDto(10.8720, 106.8030)
        )
        val (unchanged, shortCount) = GpsArtRouteOptimizer.pruneRedundantSegments(shortList)
        assertEquals(0, shortCount)
        assertEquals(shortList, unchanged)

        val withSpur = listOf(
            RoutePointDto(10.8700, 106.8030),
            RoutePointDto(10.8710, 106.8030),
            RoutePointDto(10.8710, 106.8034),
            RoutePointDto(10.87102, 106.80302),
            RoutePointDto(10.8725, 106.8030),
            RoutePointDto(10.8740, 106.8030)
        )
        val (pruned, prunedCount) = GpsArtRouteOptimizer.pruneRedundantSegments(withSpur)
        assertTrue("Expected spur to be pruned", prunedCount > 0)
        assertTrue(pruned.size < withSpur.size)
        assertFalse(pruned.contains(RoutePointDto(10.8710, 106.8034)))

        val cleanLine = (0 until 8).map { RoutePointDto(10.8700 + it * 0.001, 106.8030) }
        val (cleanOut, cleanCount) = GpsArtRouteOptimizer.pruneRedundantSegments(cleanLine)
        assertEquals(0, cleanCount)
        assertEquals(cleanLine, cleanOut)
    }

    @Test
    fun selectBestRoute_choosesShortestOrLowTrafficAppropriately() {
        assertNull(GpsArtRouteOptimizer.selectBestRoute(emptyList(), GpsArtRouteOptimizer.MODE_SHORTEST))

        val highwayRoute = buildOsrmRoute(
            1000.0,
            listOf(
                Triple("Quốc lộ 1A", "QL1A", 600.0),
                Triple("Đại lộ Phạm Văn Đồng", "", 400.0)
            )
        )
        val quietParkRoute = buildOsrmRoute(
            1250.0,
            listOf(
                Triple("Đường nội bộ Công viên Gia Định", "", 800.0),
                Triple("Phố đi bộ Nguyễn Huệ", "", 450.0)
            )
        )
        val expressRoute = buildOsrmRoute(
            1050.0,
            listOf(Triple("Cao tốc Long Thành", "CT01", 1050.0)),
            maneuverType = "uturn"
        )

        val candidates = listOf(quietParkRoute, highwayRoute, expressRoute)
        val bestShortest = GpsArtRouteOptimizer.selectBestRoute(candidates, GpsArtRouteOptimizer.MODE_SHORTEST)
        assertSame(highwayRoute, bestShortest)

        val bestLowTraffic = GpsArtRouteOptimizer.selectBestRoute(candidates, GpsArtRouteOptimizer.MODE_LOW_TRAFFIC)
        assertSame(quietParkRoute, bestLowTraffic)
    }

    @Test
    fun scaleShapePoints_preservesCentroidRatioAndHandlesInvalidScale() {
        assertTrue(GpsArtRouteOptimizer.scaleShapePoints(emptyList(), 2.0).isEmpty())
        val single = listOf(RoutePointDto(10.87, 106.803))
        assertEquals(single, GpsArtRouteOptimizer.scaleShapePoints(single, 2.0))

        val square = listOf(
            RoutePointDto(10.8700, 106.8000),
            RoutePointDto(10.8720, 106.8000),
            RoutePointDto(10.8720, 106.8020),
            RoutePointDto(10.8700, 106.8020),
            RoutePointDto(10.8700, 106.8000)
        )
        assertEquals(square, GpsArtRouteOptimizer.scaleShapePoints(square, 0.0))
        assertEquals(square, GpsArtRouteOptimizer.scaleShapePoints(square, -1.5))
        assertEquals(square, GpsArtRouteOptimizer.scaleShapePoints(square, Double.NaN))

        val scaled = GpsArtRouteOptimizer.scaleShapePoints(square, 2.0)
        assertEquals(square.size, scaled.size)
        assertEquals(scaled.first(), scaled.last())

        val origCore = square.dropLast(1)
        val scaledCore = scaled.dropLast(1)
        assertEquals(origCore.map { it.lat }.average(), scaledCore.map { it.lat }.average(), 1e-5)
        assertEquals(origCore.map { it.lng }.average(), scaledCore.map { it.lng }.average(), 1e-5)

        val origDist = GpsArtDrawingState.computePathDistanceKm(square)
        val scaledDist = GpsArtDrawingState.computePathDistanceKm(scaled)
        assertTrue("Expected ~2x distance, got ${scaledDist / origDist}", abs(scaledDist / origDist - 2.0) < 0.02)
    }

    @Test
    fun modeHelpersAndTargetDistanceValidation_workCorrectly() {
        assertEquals("low_traffic", GpsArtRouteOptimizer.normalizeRouteMode(" LOW_TRAFFIC "))
        assertEquals("shape_distance", GpsArtRouteOptimizer.normalizeRouteMode("shape_distance"))
        assertEquals("shortest", GpsArtRouteOptimizer.normalizeRouteMode("unknown"))
        assertEquals("shortest", GpsArtRouteOptimizer.normalizeRouteMode(null))

        assertEquals("Ít xe cộ", GpsArtRouteOptimizer.modeDisplayLabel("low_traffic"))
        assertEquals("Theo hình & KM", GpsArtRouteOptimizer.modeDisplayLabel("shape_distance"))
        assertEquals("Ngắn nhất", GpsArtRouteOptimizer.modeDisplayLabel("shortest"))

        assertEquals(4.5, GpsArtRouteOptimizer.parseTargetDistanceKm("4,5") ?: -1.0, 1e-6)
        assertNull(GpsArtRouteOptimizer.parseTargetDistanceKm("   "))
        assertNull(GpsArtRouteOptimizer.parseTargetDistanceKm("abc"))

        assertTrue(GpsArtRouteOptimizer.isValidTargetDistanceKm(0.3))
        assertTrue(GpsArtRouteOptimizer.isValidTargetDistanceKm(50.0))
        assertFalse(GpsArtRouteOptimizer.isValidTargetDistanceKm(0.29))
        assertFalse(GpsArtRouteOptimizer.isValidTargetDistanceKm(50.1))
        assertFalse(GpsArtRouteOptimizer.isValidTargetDistanceKm(Double.NaN))
    }

    @Test
    fun matchDrawingModels_serializeAndDeserializeNewFieldsWithGson() {
        val gson = Gson()
        val request = MatchDrawingRequest(
            points = listOf(RoutePointDto(10.8700, 106.8030), RoutePointDto(10.8730, 106.8060)),
            snap_to_road = true,
            name = "Vòng công viên",
            city = "Thủ Đức",
            route_mode = GpsArtRouteOptimizer.MODE_SHAPE_DISTANCE,
            target_distance_km = 5.5,
            prune_redundant = true
        )
        val reqJson = gson.toJson(request)
        assertTrue(reqJson.contains("\"route_mode\":\"shape_distance\""))
        assertTrue(reqJson.contains("\"target_distance_km\":5.5"))
        assertTrue(reqJson.contains("\"prune_redundant\":true"))

        val decodedReq = gson.fromJson(reqJson, MatchDrawingRequest::class.java)
        assertEquals(request, decodedReq)

        val respJson = """
            {
              "id": 9001,
              "name": "Vòng công viên",
              "distance_km": 5.42,
              "city": "Thủ Đức",
              "icon_key": "pencil",
              "snapped": true,
              "match_score": 93,
              "closed_loop": true,
              "reason": null,
              "route_mode": "shape_distance",
              "pruned_segments": 2,
              "target_distance_km": 5.5,
              "optimization_note": "Giữ hình vẽ & hiệu chỉnh độ dài mục tiêu (5.5 km); đã cắt bỏ 2 đoạn thừa",
              "points": [
                {"lat": 10.87, "lng": 106.803},
                {"lat": 10.873, "lng": 106.806}
              ]
            }
        """.trimIndent()
        val resp = gson.fromJson(respJson, MatchDrawingResponse::class.java)
        assertEquals("shape_distance", resp.route_mode)
        assertEquals(2, resp.pruned_segments)
        assertEquals(5.5, resp.target_distance_km ?: -1.0, 1e-6)
        assertNotNull(resp.optimization_note)
        assertTrue(resp.optimization_note!!.contains("2 đoạn thừa"))
        assertEquals(2, resp.points.size)
        assertEquals("9001", resp.toRouteDto().id)
    }

    @Test
    fun offsetLoopWaypointsAndRankLoopCandidate_followOneSideAndThreeTierPriority() {
        val lat = 10.8707
        val lon = 106.8021
        val east = GpsArtRouteOptimizer.buildOffsetLoopWaypoints(lat, lon, 0.8, 90.0)
        assertEquals(5, east.size)
        assertEquals(east.first(), east.last())
        assertTrue(east.drop(1).dropLast(1).all { it.lng > lon })

        val west = GpsArtRouteOptimizer.buildOffsetLoopWaypoints(lat, lon, 0.8, 270.0)
        assertTrue(west.drop(1).dropLast(1).all { it.lng < lon })

        val closedPts = listOf(RoutePointDto(lat, lon), RoutePointDto(lat + 0.0001, lon))
        val openPts = listOf(RoutePointDto(lat, lon), RoutePointDto(lat + 0.005, lon))
        val closedBusy = GpsArtRouteOptimizer.rankLoopCandidate(lat, lon, closedPts, 3.4, 3.0, 1.4)
        val openQuiet = GpsArtRouteOptimizer.rankLoopCandidate(lat, lon, openPts, 3.0, 3.0, 0.8)
        val closedQuiet = GpsArtRouteOptimizer.rankLoopCandidate(lat, lon, closedPts, 3.2, 3.0, 0.85)
        val closedExact = GpsArtRouteOptimizer.rankLoopCandidate(lat, lon, closedPts, 3.02, 3.0, 0.85)
        assertTrue(closedBusy < openQuiet)
        assertTrue(closedQuiet < closedBusy)
        assertTrue(closedExact < closedQuiet)
    }

    @Test
    fun pruneRedundantSegments_preservesWideLoopAndPrunesNarrowSpur() {
        val intersection = RoutePointDto(10.8710, 106.8030)
        val loopApex = RoutePointDto(10.87136, 106.80337)
        val leadIn = listOf(RoutePointDto(10.8680, 106.8030), RoutePointDto(10.8695, 106.8030))
        val leadOut = listOf(
            RoutePointDto(10.8720, 106.8030), RoutePointDto(10.8730, 106.8030),
            RoutePointDto(10.8740, 106.8030), RoutePointDto(10.8750, 106.8030)
        )
        val wideLoop = leadIn + listOf(
            intersection, RoutePointDto(10.87136, 106.8030), loopApex,
            RoutePointDto(10.8710, 106.80337), intersection
        ) + leadOut
        val (keptLoop, widePrunedCount) = GpsArtRouteOptimizer.pruneRedundantSegments(wideLoop)
        assertEquals(0, widePrunedCount)
        assertTrue(keptLoop.contains(loopApex))

        val spurApex = RoutePointDto(10.8710, 106.80373)
        val narrowSpur = leadIn + listOf(
            intersection, RoutePointDto(10.87101, 106.80337), spurApex,
            RoutePointDto(10.87099, 106.80337), RoutePointDto(10.8710, 106.80302)
        ) + leadOut
        val (prunedSpur, spurPrunedCount) = GpsArtRouteOptimizer.pruneRedundantSegments(narrowSpur)
        assertTrue("Expected narrow spur to be pruned", spurPrunedCount >= 1)
        assertTrue(prunedSpur.size < narrowSpur.size)
        assertFalse(prunedSpur.contains(spurApex))
    }

    @Test
    fun applyAutoCloseLoop_doesNotDuplicateAlreadyClosedLoop() {
        val start = RoutePointDto(10.8700, 106.8030)
        val alreadyClosed = listOf(
            start,
            RoutePointDto(10.8710, 106.8030),
            RoutePointDto(10.8710, 106.8040),
            RoutePointDto(10.8700, 106.8040),
            start
        )
        val (closed, didClose) = GpsArtDrawingState.applyAutoCloseLoop(alreadyClosed)
        assertTrue(didClose)
        assertEquals(alreadyClosed.size, closed.size)
        assertEquals(alreadyClosed, closed)
        assertFalse(closed[closed.lastIndex - 1] == closed.last())
    }

    @Test
    fun pruneRedundantSegments_cutsDeep400mSpurAndSharpUturnWhilePreservingMainLoop() {
        // 1. Nhánh cụt sâu ~200m một chiều (~400m đi-về) trên tuyến chính ~1.3km
        val deepSpurApex = RoutePointDto(10.8750, 106.80483)
        val routeWith400mSpur = listOf(
            RoutePointDto(10.8700, 106.8030),
            RoutePointDto(10.8725, 106.8030),
            RoutePointDto(10.8750, 106.8030),
            RoutePointDto(10.8750, 106.8039),
            deepSpurApex,
            RoutePointDto(10.8750, 106.8039),
            RoutePointDto(10.8750, 106.80302),
            RoutePointDto(10.8780, 106.8030),
            RoutePointDto(10.8800, 106.8030),
            RoutePointDto(10.8820, 106.8030)
        )
        val (prunedSpur, spurCount) = GpsArtRouteOptimizer.pruneRedundantSegments(routeWith400mSpur)
        assertTrue("Expected ~400m dead-end spur to be pruned", spurCount >= 1)
        assertFalse(prunedSpur.contains(deepSpurApex))

        // 2. Đỉnh U-turn góc gấp > 140° (chân mở rộng > 28m để kích hoạt findSharpBacktrackSpan)
        val uturnApex = RoutePointDto(10.8734, 106.8034)
        val routeWithSharpUturn = listOf(
            RoutePointDto(10.8700, 106.8030),
            RoutePointDto(10.8730, 106.8030),
            uturnApex,
            RoutePointDto(10.87305, 106.80338),
            RoutePointDto(10.8760, 106.80338),
            RoutePointDto(10.8800, 106.80338)
        )
        val (prunedUturn, uturnCount) = GpsArtRouteOptimizer.pruneRedundantSegments(routeWithSharpUturn)
        assertTrue("Expected >140° U-turn spike to be pruned", uturnCount >= 1)
        assertFalse(prunedUturn.contains(uturnApex))

        // 3. Bảo toàn vòng lặp khép kín chính (~1.76km)
        val mainClosedLoop = listOf(
            RoutePointDto(10.8700, 106.8030),
            RoutePointDto(10.8720, 106.8030),
            RoutePointDto(10.8740, 106.8030),
            RoutePointDto(10.8740, 106.8050),
            RoutePointDto(10.8740, 106.8070),
            RoutePointDto(10.8720, 106.8070),
            RoutePointDto(10.8700, 106.8070),
            RoutePointDto(10.8700, 106.8050),
            RoutePointDto(10.8700, 106.8030)
        )
        val (keptLoop, loopPrunedCount) = GpsArtRouteOptimizer.pruneRedundantSegments(mainClosedLoop)
        assertEquals(0, loopPrunedCount)
        assertEquals(mainClosedLoop, keptLoop)
    }
}
