package com.example.runtrack

import com.example.runtrack.RunSummaryActivity.Companion.SummaryMapMode
import com.example.runtrack.network.model.dashboard.RoutePointDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunSummaryMapStateTest {

    @Test
    fun emptyOrNullRoutePoints_hidesMapAndShowsNoGpsPlaceholder() {
        val emptyState = RunSummaryActivity.resolveSummaryMapUiState(
            activityType = "Chạy ngoài trời",
            title = "Buổi chạy sáng",
            routePoints = emptyList()
        )
        assertEquals(SummaryMapMode.NO_GPS_PLACEHOLDER, emptyState.mode)
        assertFalse(emptyState.showGoogleMap)
        assertEquals("NO GPS ROUTE", emptyState.gpsBadgeText)
        assertEquals("BUỔI CHẠY KHÔNG CÓ GPS", emptyState.placeholderMessage)

        val nullState = RunSummaryActivity.resolveSummaryMapUiState(
            activityType = "Chạy ngoài trời",
            title = "Buổi chạy chiều",
            routePoints = null
        )
        assertEquals(SummaryMapMode.NO_GPS_PLACEHOLDER, nullState.mode)
        assertFalse(nullState.showGoogleMap)
        assertEquals("NO GPS ROUTE", nullState.gpsBadgeText)
        assertEquals("BUỔI CHẠY KHÔNG CÓ GPS", nullState.placeholderMessage)
    }

    @Test
    fun singlePointOutdoorRun_showsGoogleMapWithSinglePointModeAndGpsLockedBadge() {
        val singlePoint = listOf(RoutePointDto(10.8700, 106.8030))
        val state = RunSummaryActivity.resolveSummaryMapUiState(
            activityType = "Chạy ngoài trời",
            title = "Chạy khởi động",
            routePoints = singlePoint
        )
        assertEquals(SummaryMapMode.SINGLE_POINT_MARKER, state.mode)
        assertTrue(state.showGoogleMap)
        assertEquals("GPS LOCKED", state.gpsBadgeText)
        assertNull(state.placeholderMessage)
    }

    @Test
    fun multiPointOutdoorRun_showsGoogleMapWithPolylineRouteAndGpsLockedBadge() {
        val route = listOf(
            RoutePointDto(10.8700, 106.8030),
            RoutePointDto(10.8710, 106.8035),
            RoutePointDto(10.8720, 106.8040)
        )
        val state = RunSummaryActivity.resolveSummaryMapUiState(
            activityType = "Chạy ngoài trời",
            title = "Vòng công viên",
            routePoints = route
        )
        assertEquals(SummaryMapMode.POLYLINE_ROUTE, state.mode)
        assertTrue(state.showGoogleMap)
        assertEquals("GPS LOCKED", state.gpsBadgeText)
        assertNull(state.placeholderMessage)
    }

    @Test
    fun treadmillRunWithRoutePoints_stillHidesMapAndShowsIndoorPlaceholder() {
        val route = listOf(
            RoutePointDto(10.8700, 106.8030),
            RoutePointDto(10.8710, 106.8035)
        )
        val state = RunSummaryActivity.resolveSummaryMapUiState(
            activityType = "Máy chạy bộ",
            title = "Chạy trong nhà",
            routePoints = route
        )
        assertEquals(SummaryMapMode.INDOOR_PLACEHOLDER, state.mode)
        assertFalse(state.showGoogleMap)
        assertEquals("NO GPS ROUTE", state.gpsBadgeText)
        assertEquals("MÁY CHẠY BỘ TRONG NHÀ", state.placeholderMessage)
    }
}
