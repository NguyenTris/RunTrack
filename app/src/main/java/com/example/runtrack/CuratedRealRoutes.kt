package com.example.runtrack

import android.content.Context
import com.example.runtrack.network.model.community.GpsArtRouteDto
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

object CuratedRealRoutes {

    private const val ASSET_FILE_NAME = "curated_real_routes.json"
    private const val MIN_REAL_ROUTE_POINTS = 20

    private val LEGACY_SYNTHETIC_ROUTE_NAMES = setOf(
        "trái tim hồ gươm",
        "khủng long hồ tây",
        "sét đánh thủ thiêm",
        "ngôi sao công viên gia định"
    )

    @Volatile
    private var cachedRoutes: List<GpsArtRouteDto>? = null

    fun load(context: Context): List<GpsArtRouteDto> {
        cachedRoutes?.let { return it }
        synchronized(this) {
            cachedRoutes?.let { return it }
            val loaded = runCatching {
                val json = context.assets.open(ASSET_FILE_NAME).bufferedReader().use { it.readText() }
                val listType = object : TypeToken<List<GpsArtRouteDto>>() {}.type
                val parsed: List<GpsArtRouteDto> = Gson().fromJson(json, listType) ?: emptyList()
                parsed.mapIndexed { index, route ->
                    route.copy(id = "curated_${index + 1}")
                }
            }.getOrDefault(emptyList())
            if (loaded.isNotEmpty()) {
                cachedRoutes = loaded
            }
            return loaded
        }
    }

    fun isSyntheticLegacyRoute(route: GpsArtRouteDto): Boolean =
        route.points.size < MIN_REAL_ROUTE_POINTS ||
            normalizeRouteName(route.name) in LEGACY_SYNTHETIC_ROUTE_NAMES

    fun preferRealRoutes(
        serverRoutes: List<GpsArtRouteDto>,
        curatedRoutes: List<GpsArtRouteDto>
    ): List<GpsArtRouteDto> {
        val realServerRoutes = serverRoutes.filterNot { isSyntheticLegacyRoute(it) }
        val realServerByName = LinkedHashMap<String, GpsArtRouteDto>()
        for (route in realServerRoutes) {
            val key = normalizeRouteName(route.name)
            if (key !in realServerByName) {
                realServerByName[key] = route
            }
        }

        val merged = ArrayList<GpsArtRouteDto>(curatedRoutes.size + realServerRoutes.size)
        val seenNames = HashSet<String>()

        for (curated in curatedRoutes) {
            val key = normalizeRouteName(curated.name)
            if (seenNames.add(key)) {
                merged.add(realServerByName[key] ?: curated)
            }
        }

        for (serverRoute in realServerRoutes) {
            val key = normalizeRouteName(serverRoute.name)
            if (seenNames.add(key)) {
                merged.add(serverRoute)
            }
        }

        return merged
    }

    private fun normalizeRouteName(name: String): String =
        name.trim().lowercase()
}
