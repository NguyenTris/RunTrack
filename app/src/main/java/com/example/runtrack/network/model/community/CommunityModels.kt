package com.example.runtrack.network.model.community

import com.example.runtrack.network.model.dashboard.RoutePointDto
import com.example.runtrack.network.model.search.ClubResponse
import com.google.gson.annotations.SerializedName

data class CreateClubRequest(
    val name: String,
    val description: String = "",
    val location: String = ""
)

data class CreateClubEventRequest(
    val title: String,
    val event_time: String,
    val location: String,
    val description: String = ""
)

data class ClubMemberDto(
    val user_id: Int = 0,
    val full_name: String = "",
    val avatar_url: String? = null,
    val role: String = "Thành viên",
    @SerializedName(value = "total_km", alternate = ["total_distance_km"])
    val total_km: Double = 0.0,
    @SerializedName(value = "weekly_distance_km", alternate = ["weekly_km"])
    val weekly_distance_km: Double = 0.0
)

data class ClubEventItemDto(
    @SerializedName(value = "event_id", alternate = ["id"])
    val event_id: Int = 0,
    val title: String = "",
    @SerializedName(value = "event_time", alternate = ["schedule_text", "time", "scheduled_at"])
    val event_time: String = "",
    val location: String = "",
    val registered_count: Int = 0,
    @SerializedName(value = "is_registered", alternate = ["is_joined"])
    val is_registered: Boolean = false
)

data class ClubDetailResponse(
    val club_id: Int = 0,
    val name: String = "",
    val description: String = "",
    val location: String? = null,
    val created_at: String? = null,
    val member_count: Int = 0,
    val total_distance_km: Double = 0.0,
    val active_members_week: Int = 0,
    val is_joined: Boolean = false,
    val is_owner: Boolean = false,
    val current_user_role: String? = null,
    val latest_event: ClubEventItemDto? = null,
    val members: List<ClubMemberDto> = emptyList(),
    val events: List<ClubEventItemDto> = emptyList()
)

data class ClubInvitationDto(
    val id: Int = 0,
    val club_id: Int = 0,
    val club_name: String = "",
    val inviter_id: Int = 0,
    val inviter_name: String = "",
    val inviter_avatar_url: String? = null,
    val club_member_count: Int = 0,
    val created_at: String? = null
)

data class MyClubsResponse(
    val joined_clubs: List<ClubResponse> = emptyList(),
    val pending_invitations: List<ClubInvitationDto> = emptyList()
)

data class GpsArtRouteDto(
    val id: String = "",
    val name: String = "",
    val distance_km: Double = 0.0,
    val city: String = "",
    val icon_key: String = "target",
    val points: List<RoutePointDto> = emptyList()
)

data class MatchDrawingRequest(
    val points: List<RoutePointDto>,
    val snap_to_road: Boolean,
    val name: String? = null,
    val city: String? = null,
    val route_mode: String = "shortest",
    val target_distance_km: Double? = null,
    val prune_redundant: Boolean = true
)

data class MatchDrawingResponse(
    val id: Int = 0,
    val name: String = "",
    val distance_km: Double = 0.0,
    val city: String = "",
    val icon_key: String = "target",
    val snapped: Boolean = false,
    val match_score: Int = 0,
    val closed_loop: Boolean = false,
    val reason: String? = null,
    val route_mode: String = "shortest",
    val pruned_segments: Int = 0,
    val target_distance_km: Double? = null,
    val optimization_note: String? = null,
    val points: List<RoutePointDto> = emptyList()
) {
    fun toRouteDto(): GpsArtRouteDto = GpsArtRouteDto(
        id = id.toString(),
        name = name,
        distance_km = distance_km,
        city = city,
        icon_key = icon_key,
        points = points
    )
}
