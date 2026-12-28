package com.macjuu.nanoclawtalk.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReactionsTest {
    @Test
    fun `only the four fixed emoji are allowed`() {
        assertEquals(listOf("👍", "👎", "✅", "❓"), Reactions.allowed)
        Reactions.allowed.forEach { assertTrue(Reactions.isValid(it)) }
        assertFalse(Reactions.isValid("🔥"))
        assertFalse(Reactions.isValid(""))
        assertNull(Reactions.meaning("🔥"))
    }

    @Test
    fun `the agent text carries the meaning, the target id and a one-line excerpt`() {
        val text = Reactions.messageText("👍", 42, "Line one\nline two   and more")
        assertEquals("Reacted 👍 (good bot) to your message #42: \"Line one line two and more\"", text)
        assertTrue(Reactions.messageText("✅", 1, "ok").contains("agree / confirm"))
        assertTrue(Reactions.messageText("❓", 1, "ok").contains("I do not understand"))
        assertTrue(Reactions.messageText("👎", 1, "ok").contains("bad bot"))
    }

    @Test
    fun `double quotes in the reply are neutralised in the excerpt`() {
        assertEquals("say 'hi' now", Reactions.excerpt("say \"hi\" now"))
        assertEquals(
            "Reacted 👍 (good bot) to your message #7: \"say 'hi' now\"",
            Reactions.messageText("👍", 7, "say \"hi\" now"),
        )
    }

    @Test
    fun `long replies are trimmed to a 160 character excerpt with an ellipsis`() {
        val excerpt = Reactions.excerpt("x".repeat(500))
        assertEquals(161, excerpt.length)
        assertEquals("…", excerpt.last().toString())
        assertTrue(Reactions.messageText("👍", 1, "y".repeat(500)).length < 300)
    }
}
