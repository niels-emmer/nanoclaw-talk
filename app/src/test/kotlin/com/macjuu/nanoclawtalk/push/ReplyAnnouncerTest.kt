package com.macjuu.nanoclawtalk.push

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import com.macjuu.nanoclawtalk.data.ReplyRow
import com.macjuu.nanoclawtalk.voice.VoiceSpeaker
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The persisted last_spoken_seq is the single dedupe key. The seq is committed when the
 * utterance actually starts (main looper is paused in these tests, so it stays unclaimed while
 * queued but the in-memory claim still blocks a duplicate speak). Silent, vibrate, Do Not
 * Disturb never speak and never claim the reply.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReplyAnnouncerTest {
    private lateinit var context: Context
    private lateinit var state: PushStateStore
    private lateinit var announcer: ReplyAnnouncer
    private lateinit var audio: AudioManager
    private lateinit var notifications: NotificationManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        audio = context.getSystemService(AudioManager::class.java)
        notifications = context.getSystemService(NotificationManager::class.java)
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        state = PushStateStore(context)
        announcer = ReplyAnnouncer(context, state, VoiceSpeaker(context))
    }

    @After
    fun tearDown() =
        runBlocking {
            state.setLastSpokenSeq(0)
            state.setEndpoint(null)
        }

    @Test
    fun `speaks a reply newer than the persisted seq once`() =
        runBlocking {
            announcer.markSpokenThrough(3)
            val replies = listOf(ReplyRow(3, "old"), ReplyRow(4, "new answer"))
            assertEquals(ReplyAnnouncer.Outcome.SPOKE, announcer.speakNewReplies(replies))
            // While the utterance is queued the in-memory claim blocks a second speak…
            assertEquals(ReplyAnnouncer.Outcome.NOTHING_NEW, announcer.speakNewReplies(replies))
            // …and the persisted seq is committed when the utterance actually starts, not before.
            assertEquals(3L, state.lastSpokenSeqOnce())
        }

    @Test
    fun `does not speak history at or below the baseline and never rewinds`() =
        runBlocking {
            announcer.markSpokenThrough(5)
            assertEquals(ReplyAnnouncer.Outcome.NOTHING_NEW, announcer.speakNewReplies(listOf(ReplyRow(4, "old"))))
            announcer.markSpokenThrough(2)
            assertEquals(5L, state.lastSpokenSeqOnce())
        }

    @Test
    fun `silent mode suppresses speech without claiming the reply`() =
        runBlocking {
            audio.ringerMode = AudioManager.RINGER_MODE_SILENT
            assertEquals(
                ReplyAnnouncer.Outcome.SILENT_MODE,
                announcer.speakNewReplies(listOf(ReplyRow(7, "quiet answer"))),
            )
            assertEquals(0L, state.lastSpokenSeqOnce())

            audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
            assertEquals(
                ReplyAnnouncer.Outcome.SPOKE,
                announcer.speakNewReplies(listOf(ReplyRow(7, "quiet answer"))),
            )
        }

    @Test
    fun `vibrate ringer mode suppresses speech`() =
        runBlocking {
            audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
            assertEquals(
                ReplyAnnouncer.Outcome.SILENT_MODE,
                announcer.speakNewReplies(listOf(ReplyRow(1, "hi"))),
            )
        }

    @Test
    fun `do not disturb suppresses speech even with a normal ringer`() =
        runBlocking {
            audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
            notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            assertEquals(
                ReplyAnnouncer.Outcome.SILENT_MODE,
                announcer.speakNewReplies(listOf(ReplyRow(9, "dnd answer"))),
            )
            assertEquals(0L, state.lastSpokenSeqOnce())
            notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            assertEquals(
                ReplyAnnouncer.Outcome.SPOKE,
                announcer.speakNewReplies(listOf(ReplyRow(9, "dnd answer"))),
            )
        }
}
