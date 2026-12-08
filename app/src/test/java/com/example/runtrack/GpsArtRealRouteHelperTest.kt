package com.example.runtrack

import com.example.runtrack.network.model.community.GpsArtRouteDto
import com.example.runtrack.network.model.dashboard.RoutePointDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsArtRealRouteHelperTest {

    @Test
    fun fallbackRoutes_returnsEmptySoNoFakeWaterPolygonsDrawn() {
        assertTrue(GpsArtMapHelper.fallbackRoutes().isEmpty())
    }

    @Test
    fun formatEtaRange_andTurnsSubtitle_formatSensibly() {
        assertEquals("-- PHÚT", GpsArtMapHelper.formatEtaRange(0.0))
        assertEquals("28-33 PHÚT", GpsArtMapHelper.formatEtaRange(5.0))
        assertEquals("Đang tính đường phố thật", GpsArtMapHelper.formatTurnsSubtitle(1))
        assertEquals("6 đoạn bám đường thật", GpsArtMapHelper.formatTurnsSubtitle(48))
    }

    @Test
    fun toHotRoute_andToSuggestion_mapRealRouteMetadata() {
        val points = listOf(RoutePointDto(10.87, 106.803), RoutePointDto(10.872, 106.805))
        val dto = GpsArtRouteDto(
            id = "102",
            name = "Vòng Chạy Chuẩn 5km",
            distance_km = 5.15,
            city = "Thủ Đức",
            icon_key = "heart",
            points = points
        )
        val hot = GpsArtMapHelper.toHotRoute(dto)
        assertEquals("102", hot.id)
        assertEquals("Vòng Chạy Chuẩn 5km", hot.title)
        assertEquals("Thủ Đức • Bám đường thật", hot.subtitle)
        assertEquals("5.2 KM", hot.distance)
        assertEquals("5KM ROAD", hot.badgeTag)
        assertEquals(points, hot.points)

        val suggestion = GpsArtMapHelper.toSuggestion(dto)
        assertEquals("5.15 KM", suggestion.distance)
        assertEquals(R.drawable.ic_heart, suggestion.iconResId)
        assertEquals(R.drawable.ic_dinosaur, GpsArtMapHelper.resolveIconRes("dino"))
    }

    @Test
    fun drawMiniRouteBitmap_returnsNullForInsufficientPoints() {
        assertNull(GpsArtMapHelper.drawMiniRouteBitmap(null))
        assertNull(GpsArtMapHelper.drawMiniRouteBitmap(emptyList()))
        assertNull(GpsArtMapHelper.drawMiniRouteBitmap(listOf(RoutePointDto(10.0, 106.0))))
    }
}
