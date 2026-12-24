package com.eventflow.couple.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReactionsTest {

    @Test
    fun emojiWhitelistHasTwelveDistinctEntries() {
        assertEquals(12, Reactions.EMOJIS.size)
        assertEquals(12, Reactions.EMOJIS.toSet().size)
        assertTrue(Reactions.isAllowed("❤️"))
        assertTrue(Reactions.isAllowed("🍲"))
        assertFalse(Reactions.isAllowed("💩"))
        assertFalse(Reactions.isAllowed(""))
    }

    @Test
    fun toggleFollowsAddSwitchRemove() {
        assertEquals(Reactions.Toggle.ADD, Reactions.toggle(null, "❤️"))
        assertEquals(Reactions.Toggle.ADD, Reactions.toggle("", "❤️"))
        assertEquals(Reactions.Toggle.SWITCH, Reactions.toggle("❤️", "🥰"))
        assertEquals(Reactions.Toggle.REMOVE, Reactions.toggle("❤️", "❤️"))
    }

    @Test
    fun commentLimitIsFiftyCharsAfterTrim() {
        val fifty = "好".repeat(50)
        assertTrue(Reactions.canSendComment(fifty))
        assertTrue(Reactions.canSendComment("  $fifty  "))
        assertFalse(Reactions.canSendComment("好".repeat(51)))
        assertFalse(Reactions.canSendComment("   "))
        assertEquals(50, Reactions.normalizeComment(" $fifty ").length)
        assertEquals(50, Reactions.normalizeComment("好".repeat(60)).length)
        assertEquals("抱抱", Reactions.normalizeComment("  抱抱  "))
    }
}
