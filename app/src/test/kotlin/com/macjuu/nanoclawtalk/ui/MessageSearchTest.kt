package com.macjuu.nanoclawtalk.ui

import com.macjuu.nanoclawtalk.data.ChatItem
import com.macjuu.nanoclawtalk.data.PendingVisual
import com.macjuu.nanoclawtalk.data.Sender
import org.junit.Assert.assertEquals
import org.junit.Test

class MessageSearchTest {
    private val items =
        listOf(
            ChatItem("m-1", Sender.USER, "What's on my plate today?", seq = 1),
            ChatItem("m-2", Sender.REPLY, "**Two things:** the build is green", seq = 2),
            ChatItem("m-3", Sender.USER, "Yes — and remind me about the Build", seq = 3),
            ChatItem("p-4", Sender.USER, "unsent build question", pending = PendingVisual.SENDING),
            ChatItem("m-5", Sender.REPLY, "build stopped", seq = 5, notice = "cancelled"),
        )

    @Test
    fun `matching is case-insensitive and newest first`() {
        val hits = searchMessages(items, "build")

        assertEquals(listOf(3L, 2L), hits.map { it.seq })
    }

    @Test
    fun `a trimmed query matches and surrounding whitespace is ignored`() {
        assertEquals(listOf(2L), searchMessages(items, "  GREEN  ").map { it.seq })
    }

    @Test
    fun `a blank query returns nothing`() {
        assertEquals(emptyList<ChatItem>(), searchMessages(items, "   "))
        assertEquals(emptyList<ChatItem>(), searchMessages(items, ""))
    }

    @Test
    fun `notices and unsent turns are not results`() {
        // The notice text and the pending turn both contain "build" but neither is a
        // server message with a seq to jump to.
        val hits = searchMessages(items, "build")

        assertEquals(2, hits.size)
        assertEquals(emptyList<Long?>(), hits.filter { it.notice != null || it.pending != null }.map { it.seq })
    }

    @Test
    fun `no match returns an empty list`() {
        assertEquals(emptyList<ChatItem>(), searchMessages(items, "dentist"))
    }
}
