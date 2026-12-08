package com.example.runtrack

import com.example.runtrack.network.model.dashboard.ActivityItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalActivityStoreTest {

    private fun sampleActivity(id: String, title: String, distanceKm: Float = 3.0f): ActivityItem =
        ActivityItem(
            id = id,
            title = title,
            distance_km = distanceKm,
            duration_seconds = 900
        )

    @Test
    fun resolveSyncDistanceKm_clampsZeroNegativeNonFiniteAndTinyValues() {
        assertEquals(0.01, LocalActivityStore.resolveSyncDistanceKm(0.0), 1e-9)
        assertEquals(0.01, LocalActivityStore.resolveSyncDistanceKm(-1.5), 1e-9)
        assertEquals(0.01, LocalActivityStore.resolveSyncDistanceKm(Double.NaN), 1e-9)
        assertEquals(0.01, LocalActivityStore.resolveSyncDistanceKm(Double.POSITIVE_INFINITY), 1e-9)
        assertEquals(0.01, LocalActivityStore.resolveSyncDistanceKm(Double.NEGATIVE_INFINITY), 1e-9)
        assertEquals(0.01, LocalActivityStore.resolveSyncDistanceKm(0.004), 1e-9)
        assertEquals(2.35, LocalActivityStore.resolveSyncDistanceKm(2.35), 1e-9)
    }

    @Test
    fun mergeWithServerActivities_placesPendingFirstDeduplicatesByIdAndPreservesServerOrder() {
        val pendingNewest = sampleActivity(id = "local_200", title = "Pending mới nhất")
        val pendingDuplicate = sampleActivity(id = "srv_101", title = "Pending trùng ID server")
        val server1 = sampleActivity(id = "srv_101", title = "Server trùng ID")
        val server2 = sampleActivity(id = "srv_102", title = "Server thứ 2")
        val server3 = sampleActivity(id = "srv_103", title = "Server thứ 3")

        val merged = LocalActivityStore.mergeWithServerActivities(
            serverItems = listOf(server1, server2, server3),
            pendingItems = listOf(pendingNewest, pendingDuplicate)
        )

        assertEquals(listOf("local_200", "srv_101", "srv_102", "srv_103"), merged.map { it.id })
        assertEquals("Pending mới nhất", merged[0].title)
        assertEquals("Pending trùng ID server", merged[1].title)
        assertEquals("Server thứ 2", merged[2].title)
        assertEquals("Server thứ 3", merged[3].title)
    }

    @Test
    fun mergeWithServerActivities_handlesEmptyLists() {
        assertTrue(
            LocalActivityStore.mergeWithServerActivities(emptyList(), emptyList()).isEmpty()
        )

        val serverOnly = listOf(sampleActivity("s1", "S1"), sampleActivity("s2", "S2"))
        assertEquals(
            serverOnly,
            LocalActivityStore.mergeWithServerActivities(serverOnly, emptyList())
        )

        val pendingOnly = listOf(sampleActivity("p2", "P2"), sampleActivity("p1", "P1"))
        assertEquals(
            pendingOnly,
            LocalActivityStore.mergeWithServerActivities(emptyList(), pendingOnly)
        )
    }
}
