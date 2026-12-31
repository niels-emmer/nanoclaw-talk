package com.macjuu.nanoclawtalk.ui

import com.macjuu.nanoclawtalk.data.ChatImage
import com.macjuu.nanoclawtalk.data.ChatItem
import com.macjuu.nanoclawtalk.data.PendingVisual
import com.macjuu.nanoclawtalk.data.Sender
import org.junit.Assert.assertEquals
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
    fun `a queued turn waiting for a retry still counts as working`() {
        val items =
            listOf(
                ChatItem("m-2", Sender.USER, "first"),
                ChatItem("m-3", Sender.REPLY, "answer"),
                ChatItem("p-4", Sender.USER, "queued while offline", pending = PendingVisual.QUEUED),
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

    @Test
    fun `working is true while a reaction is being sent and after its echo until the reply arrives`() {
        val sending =
            listOf(
                ChatItem("m-2", Sender.USER, "question"),
                ChatItem("m-3", Sender.REPLY, "answer", reaction = "👍", reactionPending = PendingVisual.SENDING),
            )
        assertTrue(isWorking(sending))

        val echoPending =
            listOf(
                ChatItem("m-2", Sender.USER, "question"),
                ChatItem("m-3", Sender.REPLY, "answer", reaction = "👍", awaitingReply = true),
            )
        assertTrue(isWorking(echoPending))

        val failed =
            listOf(
                ChatItem("m-2", Sender.USER, "question"),
                ChatItem("m-3", Sender.REPLY, "answer", reaction = "👍", reactionPending = PendingVisual.FAILED),
            )
        assertFalse(isWorking(failed))
    }

    @Test
    fun `a caption-less photo awaiting a reply keeps working true`() {
        val items =
            listOf(
                ChatItem("m-2", Sender.REPLY, "previous"),
                ChatItem("p-photo", Sender.USER, "", image = ChatImage.Local("/photos/x.jpg")),
            )
        assertTrue(isWorking(items))
        assertFalse(
            isWorking(
                listOf(
                    ChatItem("m-2", Sender.USER, "", seq = 2, image = ChatImage.Local("/x.jpg")),
                    ChatItem("m-3", Sender.REPLY, "ok", seq = 3),
                ),
            ),
        )
    }

    @Test
    fun `dictation is appended after existing draft text`() {
        assertEquals("hello", mergeDictation("", "hello"))
        assertEquals("hello world", mergeDictation("hello", "world"))
        assertEquals("hello world", mergeDictation("hello ", "world"))
        assertEquals("hello", mergeDictation("hello", ""))
        assertEquals("", mergeDictation("", ""))
    }

    @Test
    fun `only live replies arriving while resumed are spoken`() {
        // A reply after a reply baseline existed is live.
        assertTrue(shouldSpeakReplies(resumed = true, baseline = 3L, maxReplySeq = 5L, sentSinceLaunch = false))
        // First replies in a session are spoken only after this session sent a turn.
        assertFalse(shouldSpeakReplies(resumed = true, baseline = 0L, maxReplySeq = 3L, sentSinceLaunch = false))
        assertTrue(shouldSpeakReplies(resumed = true, baseline = 0L, maxReplySeq = 3L, sentSinceLaunch = true))
        // Nothing new, not resumed, or no baseline yet: never.
        assertFalse(shouldSpeakReplies(resumed = true, baseline = 5L, maxReplySeq = 5L, sentSinceLaunch = true))
        assertFalse(shouldSpeakReplies(resumed = false, baseline = 3L, maxReplySeq = 5L, sentSinceLaunch = true))
        assertFalse(shouldSpeakReplies(resumed = true, baseline = null, maxReplySeq = 5L, sentSinceLaunch = true))
    }
}
