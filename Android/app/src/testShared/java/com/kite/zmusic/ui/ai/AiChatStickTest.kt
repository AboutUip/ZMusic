package com.kite.zmusic.ui.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiChatStickTest {
    @Test
    fun notIntervenedFollowsEvenWhenNotAtBottom() {
        val stick = AiChatStick(userIntervened = false, atBottom = false)
        assertTrue(aiChatFollowsTail(stick))
    }

    @Test
    fun atBottomFollows() {
        val stick = aiChatStickAfterUserScroll(
            AiChatStick(userIntervened = false, atBottom = true),
            atBottom = true,
        )
        assertTrue(stick.atBottom)
        assertFalse(stick.userIntervened)
        assertTrue(aiChatFollowsTail(stick))
    }

    @Test
    fun leavingBottomStopsFollowing() {
        val stick = aiChatStickAfterUserScroll(
            AiChatStick(userIntervened = false, atBottom = true),
            atBottom = false,
        )
        assertTrue(stick.userIntervened)
        assertFalse(stick.atBottom)
        assertFalse(aiChatFollowsTail(stick))
    }

    @Test
    fun returningToBottomFollowsAgain() {
        val left = aiChatStickAfterUserScroll(
            AiChatStick(userIntervened = false, atBottom = true),
            atBottom = false,
        )
        val back = aiChatStickAfterUserScroll(left, atBottom = true)
        assertTrue(back.userIntervened)
        assertTrue(back.atBottom)
        assertTrue(aiChatFollowsTail(back))
    }

    @Test
    fun programmaticScrollDoesNotCountAsIntervention() {
        val next = aiChatStickAfterProgrammaticScroll(
            AiChatStick(userIntervened = false, atBottom = true),
            atBottom = false,
        )
        assertFalse(next.userIntervened)
        assertTrue(aiChatFollowsTail(next))
    }

    @Test
    fun emptyListCountsAsBottom() {
        assertTrue(
            aiChatListAtBottom(
                lastVisibleIndex = -1,
                totalItems = 0,
                lastItemEnd = 0,
                viewportEnd = 0,
            ),
        )
    }
}
