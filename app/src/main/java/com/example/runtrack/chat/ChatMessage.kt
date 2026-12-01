package com.example.runtrack.chat

data class ChatMessage(
    val id: String,
    val text: String,
    val time: String,
    val isFromMe: Boolean,
    val senderAvatarUrl: String? = null,
    val createdAt: String? = null,
    val isRead: Boolean = false,
    val dateHeader: String? = null
)
