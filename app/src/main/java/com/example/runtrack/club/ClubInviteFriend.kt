package com.example.runtrack.club

data class ClubInviteFriend(
    val id: String,
    val userId: Int,
    val name: String,
    val location: String,
    val avatarUrl: String? = null,
    var isInvited: Boolean = false
)
