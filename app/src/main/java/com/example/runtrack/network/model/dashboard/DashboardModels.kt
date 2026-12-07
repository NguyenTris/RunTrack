package com.example.runtrack.network.model.dashboard

import com.google.gson.annotations.SerializedName

data class HomeStatsResponse(
    val total_distance_km: Float,
    val weekly_goal_km: Float,
    val completion_percentage: Int,
    val active_days: List<Int>? = null
)

data class RoutePointDto(
    val lat: Double,
    val lng: Double
)

data class ActivityItem(
    val id: String,
    val title: String = "Buổi chạy bộ",
    val activity_type: String = "Ngoài trời",
    val distance_km: Float,
    val duration_seconds: Int = 0,
    val duration_minutes: Int = 0,
    val avg_pace_seconds: Int = 0,
    val calories_burned: Int = 0,
    val avg_heart_rate: Int = 145,
    @SerializedName(value = "avg_cadence", alternate = ["cadence"])
    val avg_cadence: Int? = null,
    val start_time: String? = null,
    val created_at: String? = null,
    val run_date: String? = null,
    val route_points: List<RoutePointDto>? = null,
    val heart_rate_samples: List<Int>? = null
)

data class ActivityCreateRequest(
    val title: String = "Buổi chạy RunTrack",
    val activity_type: String = "Ngoài trời",
    val distance_km: Double,
    val duration_seconds: Int,
    val avg_pace_seconds: Int? = null,
    val calories_burned: Int? = null,
    val avg_heart_rate: Int? = 145,
    val route_points: List<RoutePointDto>? = null,
    val heart_rate_samples: List<Int>? = null
)

data class WeeklyActivityDay(
    val day: String,
    val date: String,
    val distance_km: Float,
    val duration_minutes: Int,
    val completed: Boolean
)

data class WeeklyActivitiesResponse(
    val week_start: String,
    val week_end: String,
    val total_distance_km: Float,
    val days: List<WeeklyActivityDay>
)
