package com.macjuu.nanoclawtalk.push

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.macjuu.nanoclawtalk.data.ChatQuestion
import com.macjuu.nanoclawtalk.data.QuestionOption
import com.macjuu.nanoclawtalk.data.ReplyRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The app's own notification after a push wake: a direct-reply field on the reply ping, and a
 * question with one answer action per option that stays hidden on the lock screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReplyNotifierTest {
    private lateinit var context: Context
    private lateinit var notifier: ReplyNotifier

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        notifier = ReplyNotifier(context)
    }

    private fun posted(): Notification {
        val manager = context.getSystemService(NotificationManager::class.java)
        return shadowOf(manager).allNotifications.last()
    }

    @Test
    fun `the reply notification offers a direct reply and stop speaking`() {
        notifier.notifyReply(syncFailed = false)

        val actions = posted().actions
        assertEquals(2, actions.size)
        assertEquals("Reply", actions[0].title)
        assertNotNull(actions[0].remoteInputs)
        assertEquals(ReplyNotifier.KEY_REPLY_TEXT, actions[0].remoteInputs!![0].resultKey)
        assertEquals("Stop speaking", actions[1].title)
    }

    @Test
    fun `several unread replies become the notification number and a counted text`() {
        notifier.notifyReply(syncFailed = false, unread = 3)

        val notification = posted()
        assertEquals(3, notification.number)
        assertEquals(
            "3 new replies — tap to open",
            notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString(),
        )
    }

    @Test
    fun `one unread reply keeps the plain text and a badge of one`() {
        notifier.notifyReply(syncFailed = false, unread = 1)

        val notification = posted()
        assertEquals(1, notification.number)
        assertEquals(
            "New reply — tap to open",
            notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString(),
        )
    }

    @Test
    fun `unreadReplyCount counts only replies newer than the seen seq`() {
        val replies = listOf(ReplyRow(2, "a"), ReplyRow(3, "b"), ReplyRow(7, "c"))

        assertEquals(0, unreadReplyCount(replies, 7))
        assertEquals(1, unreadReplyCount(replies, 3))
        assertEquals(3, unreadReplyCount(replies, 0))
    }

    @Test
    fun `a question notification carries one action per option and hides its content when locked`() {
        notifier.notifyReply(
            syncFailed = false,
            question =
                ChatQuestion(
                    questionId = "msg-1",
                    title = "Pick a repo",
                    text = "Which repo should I look at?",
                    options = listOf(QuestionOption("Talk", "talk-1"), QuestionOption("Other", "other-2")),
                ),
        )

        val notification = posted()
        val actions = notification.actions
        assertEquals(2, actions.size)
        assertEquals("Talk", actions[0].title)
        assertEquals("Other", actions[1].title)
        // Locked screen: only the redacted public version, never the question or its options.
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertNotNull(notification.publicVersion)
        assertEquals(
            "A question is waiting — tap to open",
            notification.publicVersion.extras
                .getCharSequence(Notification.EXTRA_TEXT)
                .toString(),
        )
    }
}
