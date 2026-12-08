package com.example.runtrack

import android.graphics.Bitmap
import com.example.runtrack.network.model.dashboard.RoutePointDto

data class HotRoute(
    val id: String,
    val title: String,
    val subtitle: String,
    val distance: String,
    val badgeTag: String,
    val runsCount: String,
    val imageResId: Int = R.drawable.ic_map_placeholder,
    val points: List<RoutePointDto>? = null,
    val routeBitmap: Bitmap? = null,
    val city: String = "",
    val distanceKm: Double = 0.0,
    val iconKey: String = "target"
)
