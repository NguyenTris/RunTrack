package com.example.runtrack.chat

/**
 * Chuẩn hóa mã hội thoại giữa client Android và Backend (`dm_<min>_<max>` / `club_<id>`).
 */
object ConversationIdHelper {

    fun forDirectMessage(currentUserId: Int, partnerUserId: Int): String? {
        if (currentUserId <= 0 || partnerUserId <= 0) return null
        val low = minOf(currentUserId, partnerUserId)
        val high = maxOf(currentUserId, partnerUserId)
        return "dm_${low}_${high}"
    }

    fun forClub(clubId: Int): String? {
        return if (clubId > 0) "club_$clubId" else null
    }

    fun resolve(
        existingConversationId: String?,
        currentUserId: Int,
        receiverId: Int?,
        clubId: Int?,
        isGroup: Boolean
    ): String? {
        val trimmed = existingConversationId?.trim().orEmpty()
        if (trimmed.isNotEmpty()) return trimmed
        return if (isGroup) {
            forClub(clubId ?: 0)
        } else {
            forDirectMessage(currentUserId, receiverId ?: 0)
        }
    }
}
