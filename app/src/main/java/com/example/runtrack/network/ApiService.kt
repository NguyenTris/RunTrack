package com.example.runtrack.network

import com.example.runtrack.network.model.auth.ChangePasswordRequest
import com.example.runtrack.network.model.auth.ForgotPasswordRequest
import com.example.runtrack.network.model.auth.ForgotPasswordResponse
import com.example.runtrack.network.model.auth.GoogleLoginRequest
import com.example.runtrack.network.model.auth.LoginRequest
import com.example.runtrack.network.model.auth.LoginResponse
import com.example.runtrack.network.model.auth.MessageResponse
import com.example.runtrack.network.model.auth.RegisterRequest
import com.example.runtrack.network.model.auth.ResetPasswordRequest
import com.example.runtrack.network.model.community.ClubDetailResponse
import com.example.runtrack.network.model.community.ClubEventItemDto
import com.example.runtrack.network.model.community.ClubInvitationDto
import com.example.runtrack.network.model.community.CreateClubEventRequest
import com.example.runtrack.network.model.community.CreateClubRequest
import com.example.runtrack.network.model.community.GpsArtRouteDto
import com.example.runtrack.network.model.community.MatchDrawingRequest
import com.example.runtrack.network.model.community.MatchDrawingResponse
import com.example.runtrack.network.model.community.MyClubsResponse
import com.example.runtrack.network.model.dashboard.ActivityCreateRequest
import com.example.runtrack.network.model.dashboard.ActivityItem
import com.example.runtrack.network.model.dashboard.HomeStatsResponse
import com.example.runtrack.network.model.dashboard.WeeklyActivitiesResponse
import com.example.runtrack.network.model.progress.LeaderboardResponse
import com.example.runtrack.network.model.progress.MonthProgressResponse
import com.example.runtrack.network.model.search.ClubResponse
import com.example.runtrack.network.model.search.FriendResponse
import com.example.runtrack.network.model.user.UserProfileDto
import com.example.runtrack.network.model.user.UserProfileResponse
import com.example.runtrack.network.model.user.UserProfileUpdate
import com.example.runtrack.network.model.user.UserResponse
import com.google.gson.JsonObject
import okhttp3.MultipartBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

interface ApiService {
    @POST("auth/login")
    suspend fun login(@Body request: LoginRequest): Response<LoginResponse>

    @POST("auth/google")
    suspend fun googleLogin(@Body request: GoogleLoginRequest): Response<LoginResponse>

    @POST("auth/register")
    suspend fun register(@Body request: RegisterRequest): Response<JsonObject>

    @POST("auth/logout")
    suspend fun logout(): Response<MessageResponse>

    @PUT("auth/change-password")
    suspend fun changePassword(@Body request: ChangePasswordRequest): Response<MessageResponse>

    @POST("auth/forgot-password")
    suspend fun forgotPassword(@Body request: ForgotPasswordRequest): Response<ForgotPasswordResponse>

    @POST("auth/reset-password")
    suspend fun resetPassword(@Body request: ResetPasswordRequest): Response<MessageResponse>

    @GET("progress/month")
    suspend fun getProgressMonth(
        @Query("year") year: Int? = null,
        @Query("month") month: Int? = null
    ): Response<MonthProgressResponse>

    @GET("leaderboard")
    suspend fun getLeaderboard(
        @Query("scope") scope: String = "global",
        @Query("metric") metric: String = "distance",
        @Query("limit") limit: Int = 20
    ): Response<LeaderboardResponse>

    @GET("clubs/my")
    suspend fun getMyClubs(): Response<MyClubsResponse>

    @POST("clubs")
    suspend fun createClub(@Body request: CreateClubRequest): Response<ClubDetailResponse>

    @GET("clubs/{club_id}/detail")
    suspend fun getClubDetail(@Path("club_id") clubId: Int): Response<ClubDetailResponse>

    @DELETE("clubs/{club_id}")
    suspend fun disbandClub(@Path("club_id") clubId: Int): Response<MessageResponse>

    @POST("clubs/{club_id}/leave")
    suspend fun leaveClub(@Path("club_id") clubId: Int): Response<MessageResponse>

    @POST("clubs/{club_id}/invite/{friend_id}")
    suspend fun inviteFriendToClub(
        @Path("club_id") clubId: Int,
        @Path("friend_id") friendId: Int
    ): Response<ClubInvitationDto>

    @POST("clubs/invitations/{invitation_id}/accept")
    suspend fun acceptClubInvitation(
        @Path("invitation_id") invitationId: Int
    ): Response<ClubResponse>

    @DELETE("clubs/invitations/{invitation_id}")
    suspend fun rejectClubInvitation(
        @Path("invitation_id") invitationId: Int
    ): Response<MessageResponse>

    @POST("clubs/{club_id}/events")
    suspend fun createClubEvent(
        @Path("club_id") clubId: Int,
        @Body request: CreateClubEventRequest
    ): Response<ClubEventItemDto>

    @POST("clubs/events/{event_id}/toggle-register")
    suspend fun toggleClubEventRegister(@Path("event_id") eventId: Int): Response<ClubEventItemDto>

    @GET("gps-art/routes")
    suspend fun getGpsArtRoutes(
        @Query("lat") lat: Double? = null,
        @Query("lon") lon: Double? = null,
        @Query("city") city: String? = null,
        @Query("route_mode") routeMode: String? = null,
        @Query("target_distance_km") targetDistanceKm: Double? = null
    ): Response<List<GpsArtRouteDto>>

    @POST("gps-art/match-drawing")
    suspend fun matchDrawnRoute(
        @Body request: MatchDrawingRequest
    ): Response<MatchDrawingResponse>

    @GET("user/profile")
    suspend fun getUserProfile(
        @Header("Authorization") authorization: String? = null
    ): Response<UserProfileDto>

    @GET("users/me")
    suspend fun getCurrentUser(): Response<UserResponse>

    @Multipart
    @POST("users/me/avatar")
    suspend fun uploadAvatar(
        @Part file: MultipartBody.Part
    ): Response<UserResponse>

    @PUT("user/profile")
    suspend fun updateUserProfile(
        @Body body: UserProfileUpdate
    ): Response<UserProfileResponse>

    @GET("dashboard/home-stats")
    suspend fun getHomeStats(): Response<HomeStatsResponse>

    @GET("dashboard/recent-activities")
    suspend fun getRecentActivities(
        @Query("limit") limit: Int = 5
    ): Response<List<ActivityItem>>

    @GET("activities")
    suspend fun getActivities(
        @Query("q") q: String? = null,
        @Query("search") search: String? = null,
        @Query("activity_type") activityType: String? = null,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 50
    ): Response<List<ActivityItem>>

    @GET("activities/{activity_id}")
    suspend fun getActivityById(@Path("activity_id") activityId: String): Response<ActivityItem>

    @POST("activities")
    suspend fun createActivity(@Body request: ActivityCreateRequest): Response<ActivityItem>

    @GET("activities/weekly")
    suspend fun getWeeklyActivities(): Response<WeeklyActivitiesResponse>

    @GET("search/friends")
    suspend fun searchFriends(
        @Query("q") q: String = "",
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 20
    ): Response<List<FriendResponse>>

    @GET("search/clubs")
    suspend fun searchClubs(
        @Query("q") q: String = "",
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 20
    ): Response<List<ClubResponse>>

    @POST("clubs/{club_id}/toggle-join")
    suspend fun toggleJoinClub(@Path("club_id") clubId: Int): Response<ClubResponse>

    @GET("chat/conversations")
    suspend fun getConversations(): Response<List<com.example.runtrack.network.model.chat.ConversationDto>>

    @GET("chat/messages")
    suspend fun getChatMessages(
        @Query("conversation_id") conversationId: String
    ): Response<List<com.example.runtrack.network.model.chat.ChatMessageDto>>

    @POST("chat/messages")
    suspend fun sendMessage(
        @Body request: com.example.runtrack.network.model.chat.SendMessageRequest
    ): Response<com.example.runtrack.network.model.chat.ChatMessageDto>

    @POST("chat/conversations/{conversation_id}/read")
    suspend fun markConversationRead(
        @Path("conversation_id") conversationId: String
    ): Response<JsonObject>

    @GET("friends")
    suspend fun getFriendsOverview(): Response<com.example.runtrack.network.model.friend.FriendsOverviewResponse>

    @GET("friends/search")
    suspend fun searchFriendsUsers(
        @Query("q") q: String = ""
    ): Response<List<com.example.runtrack.network.model.friend.FriendSearchUserDto>>

    @POST("friends/request/{target_user_id}")
    suspend fun sendFriendRequest(
        @Path("target_user_id") targetUserId: Int
    ): Response<com.example.runtrack.network.model.friend.FriendActionResponse>

    @POST("friends/accept/{requester_id}")
    suspend fun acceptFriendRequest(
        @Path("requester_id") requesterId: Int
    ): Response<com.example.runtrack.network.model.friend.FriendActionResponse>

    @DELETE("friends/{target_user_id}")
    suspend fun removeFriendship(
        @Path("target_user_id") targetUserId: Int
    ): Response<com.example.runtrack.network.model.friend.FriendActionResponse>
}
