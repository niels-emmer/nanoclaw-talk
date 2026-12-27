package com.macjuu.nanoclawtalk.push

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
 * The persisted last_spoken_seq is the single dedupe key: a reply spoken once is never spoken
 * again, silent/vibrate/DND suppresses speech without claiming the reply, and in normal mode
 * the newest reply is spoken once.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReplyAnnouncerTest {
    private lateinit var context: Context
    private lateinit var state: PushStateStore
    private lateinit var announcer: ReplyAnnouncer
    private lateinit var audio: AudioManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        audio = context.getSystemService(AudioManager::class.java)
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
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
            assertEquals(4L, state.lastSpokenSeqOnce())
            assertEquals(ReplyAnnouncer.Outcome.NOTHING_NEW, announcer.speakNewReplies(replies))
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
            assertEquals(7L, state.lastSpokenSeqOnce())
        }

    @Test
    fun `dnd ringer mode also suppresses speech`() =
        runBlocking {
            audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
            assertEquals(
                ReplyAnnouncer.Outcome.SILENT_MODE,
                announcer.speakNewReplies(listOf(ReplyRow(1, "hi"))),
            )
        }
}
