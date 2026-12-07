package com.example.runtrack.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConversationIdHelperTest {

    @Test
    fun forDirectMessage_sortsUserIdsSymmetrically() {
        assertEquals("dm_2_5", ConversationIdHelper.forDirectMessage(5, 2))
        assertEquals("dm_2_5", ConversationIdHelper.forDirectMessage(2, 5))
    }

    @Test
    fun forDirectMessage_returnsNullForInvalidIds() {
        assertNull(ConversationIdHelper.forDirectMessage(0, 5))
        assertNull(ConversationIdHelper.forDirectMessage(2, -1))
    }

    @Test
    fun forClub_formatsPositiveIdAndRejectsInvalid() {
        assertEquals("club_3", ConversationIdHelper.forClub(3))
        assertNull(ConversationIdHelper.forClub(0))
        assertNull(ConversationIdHelper.forClub(-2))
    }

    @Test
    fun resolve_prefersExplicitConversationIdOverFallback() {
        val result = ConversationIdHelper.resolve(
            existingConversationId = "  dm_1_9  ",
            currentUserId = 1,
            receiverId = 2,
            clubId = null,
            isGroup = false
        )
        assertEquals("dm_1_9", result)
    }

    @Test
    fun resolve_buildsDirectAndClubIdsWhenIntentExtraMissing() {
        assertEquals(
            "dm_4_10",
            ConversationIdHelper.resolve(null, currentUserId = 10, receiverId = 4, clubId = null, isGroup = false)
        )
        assertEquals(
            "club_7",
            ConversationIdHelper.resolve("", currentUserId = 10, receiverId = null, clubId = 7, isGroup = true)
        )
        assertNull(
            ConversationIdHelper.resolve(null, currentUserId = 0, receiverId = 4, clubId = null, isGroup = false)
        )
    }
}
