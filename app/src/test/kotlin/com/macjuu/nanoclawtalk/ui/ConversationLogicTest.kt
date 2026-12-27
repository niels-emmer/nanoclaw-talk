package com.macjuu.nanoclawtalk.ui

import com.macjuu.nanoclawtalk.data.ChatItem
import com.macjuu.nanoclawtalk.data.PendingVisual
import com.macjuu.nanoclawtalk.data.Sender
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationLogicTest {
    @Test
    fun `working is true while any turn is still being sent`() {
        val items =
            listOf(
                ChatItem("m-2", Sender.USER, "first"),
                ChatItem("m-3", Sender.REPLY, "answer to first"),
                ChatItem("p-2", Sender.USER, "second", pending = PendingVisual.SENDING),
                ChatItem("p-3", Sender.USER, "third", pending = PendingVisual.SENDING),
            )
        assertTrue(isWorking(items))
    }

    @Test
    fun `working stays true after a reply when the newest message is an unanswered user message`() {
        val items =
            listOf(
                ChatItem("m-2", Sender.USER, "question"),
                ChatItem("m-3", Sender.REPLY, "answer"),
                ChatItem("m-4", Sender.USER, "follow-up"),
            )
        assertTrue(isWorking(items))
    }

    @Test
    fun `working is false when the newest message is a reply and nothing is pending`() {
        val items =
            listOf(
                ChatItem("m-2", Sender.USER, "question"),
                ChatItem("m-3", Sender.REPLY, "answer"),
            )
        assertFalse(isWorking(items))
    }

    @Test
    fun `working is false for an empty thread or only failed turns`() {
        assertFalse(isWorking(emptyList()))
        assertFalse(
            isWorking(listOf(ChatItem("p-1", Sender.USER, "not sent", pending = PendingVisual.FAILED))),
        )
    }
}
