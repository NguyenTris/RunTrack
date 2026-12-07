package com.example.runtrack.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatKeyboardInsetHelperTest {

    @Test
    fun computeBottomPadding_returnsSystemBarWhenImeClosed() {
        assertEquals(48, ChatKeyboardInsetHelper.computeBottomPadding(systemBarBottom = 48, imeBottom = 0))
    }

    @Test
    fun computeBottomPadding_returnsImeBottomWhenImeLargerThanSystemBar() {
        assertEquals(780, ChatKeyboardInsetHelper.computeBottomPadding(systemBarBottom = 48, imeBottom = 780))
    }

    @Test
    fun computeBottomPadding_returnsSystemBarWhenImeSmallerThanNavBar() {
        assertEquals(96, ChatKeyboardInsetHelper.computeBottomPadding(systemBarBottom = 96, imeBottom = 40))
    }

    @Test
    fun computeBottomPadding_clampsZeroAndNegativeInputsToZero() {
        assertEquals(0, ChatKeyboardInsetHelper.computeBottomPadding(systemBarBottom = 0, imeBottom = 0))
        assertEquals(0, ChatKeyboardInsetHelper.computeBottomPadding(systemBarBottom = -10, imeBottom = -5))
        assertEquals(0, ChatKeyboardInsetHelper.computeBottomPadding(systemBarBottom = -10, imeBottom = 0))
        assertEquals(0, ChatKeyboardInsetHelper.computeBottomPadding(systemBarBottom = 0, imeBottom = -5))
    }

    @Test
    fun shouldAutoScrollToLatest_returnsFalseWhenItemCountNotPositive() {
        assertFalse(
            ChatKeyboardInsetHelper.shouldAutoScrollToLatest(
                itemCount = 0,
                oldBottom = 1800,
                newBottom = 1050,
                imeJustOpened = true
            )
        )
        assertFalse(
            ChatKeyboardInsetHelper.shouldAutoScrollToLatest(
                itemCount = -1,
                oldBottom = 1800,
                newBottom = 1050,
                imeJustOpened = true
            )
        )
    }

    @Test
    fun shouldAutoScrollToLatest_returnsTrueWhenImeJustOpenedAndHasItems() {
        assertTrue(
            ChatKeyboardInsetHelper.shouldAutoScrollToLatest(
                itemCount = 5,
                oldBottom = 0,
                newBottom = 0,
                imeJustOpened = true
            )
        )
    }

    @Test
    fun shouldAutoScrollToLatest_returnsTrueWhenRecyclerBottomShrinks() {
        assertTrue(
            ChatKeyboardInsetHelper.shouldAutoScrollToLatest(
                itemCount = 10,
                oldBottom = 1800,
                newBottom = 1050,
                imeJustOpened = false
            )
        )
    }

    @Test
    fun shouldAutoScrollToLatest_returnsFalseOnInitialLayoutWhenImeClosed() {
        assertFalse(
            ChatKeyboardInsetHelper.shouldAutoScrollToLatest(
                itemCount = 10,
                oldBottom = 0,
                newBottom = 1800,
                imeJustOpened = false
            )
        )
        assertFalse(
            ChatKeyboardInsetHelper.shouldAutoScrollToLatest(
                itemCount = 10,
                oldBottom = 0,
                newBottom = 0,
                imeJustOpened = false
            )
        )
    }

    @Test
    fun shouldAutoScrollToLatest_returnsFalseWhenExpandingOrUnchangedAndImeClosed() {
        assertFalse(
            ChatKeyboardInsetHelper.shouldAutoScrollToLatest(
                itemCount = 10,
                oldBottom = 1050,
                newBottom = 1800,
                imeJustOpened = false
            )
        )
        assertFalse(
            ChatKeyboardInsetHelper.shouldAutoScrollToLatest(
                itemCount = 10,
                oldBottom = 1800,
                newBottom = 1800,
                imeJustOpened = false
            )
        )
    }

    @Test
    fun resolveLatestPosition_handlesEmptyNegativeSingleAndMultiItemCounts() {
        assertEquals(-1, ChatKeyboardInsetHelper.resolveLatestPosition(0))
        assertEquals(-1, ChatKeyboardInsetHelper.resolveLatestPosition(-5))
        assertEquals(0, ChatKeyboardInsetHelper.resolveLatestPosition(1))
        assertEquals(24, ChatKeyboardInsetHelper.resolveLatestPosition(25))
    }
}
