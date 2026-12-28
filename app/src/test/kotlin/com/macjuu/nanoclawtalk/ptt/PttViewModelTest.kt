package com.macjuu.nanoclawtalk.ptt

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.macjuu.nanoclawtalk.data.ThreadRepository
import com.macjuu.nanoclawtalk.push.TapToPlaySignal
import com.macjuu.nanoclawtalk.voice.VoiceRecorder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PttViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        scope.cancel()
        Dispatchers.resetMain()
    }

    private class FakeSink(
        private val returnsNull: Boolean = false,
    ) : PttSendSink {
        val sent = mutableListOf<String>()

        override suspend fun send(text: String): String? {
            sent += text
            return if (returnsNull) null else "key-${sent.size}"
        }
    }

    private fun viewModel(sink: PttSendSink): PttViewModel {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return PttViewModel(VoiceRecorder(context), sink)
    }

    @Test
    fun `a final transcript is trimmed and auto-sent, then the activity finishes`() =
        runBlocking {
            val sink = FakeSink()
            val model = viewModel(sink)
            val finished = CompletableDeferred<Unit>()
            val job = launch { model.finished.collect { finished.complete(Unit) } }

            model.onFinalTranscript("  remind me to call the dentist at four  ")

            finished.await()
            job.cancel()
            assertEquals(listOf("remind me to call the dentist at four"), sink.sent)
            assertTrue(model.state.value.sending)
        }

    @Test
    fun `cancelling discards the session and blocks a late transcript`() =
        runBlocking {
            val sink = FakeSink()
            val model = viewModel(sink)
            val finished = CompletableDeferred<Unit>()
            val job = launch { model.finished.collect { finished.complete(Unit) } }

            model.cancel()
            // Even if the recognizer still delivers a final result, a cancelled PTT never sends.
            model.onFinalTranscript("should not be sent")
            model.onPermissionDenied()

            kotlinx.coroutines.withTimeout(2_000) { finished.await() }
            job.cancel()
            assertTrue(sink.sent.isEmpty())
        }

    @Test
    fun `an empty or too-long transcript shows an error and never sends`() {
        val sink = FakeSink()
        val empty = viewModel(sink)
        empty.onFinalTranscript("   ")
        assertEquals(PttPhase.ERROR, empty.state.value.phase)
        assertEquals(PttError.NO_SPEECH, empty.state.value.error)

        val long = viewModel(sink)
        long.onFinalTranscript("x".repeat(ThreadRepository.MAX_MESSAGE_LENGTH + 1))
        assertEquals(PttPhase.ERROR, long.state.value.phase)
        assertEquals(PttError.TOO_LONG, long.state.value.error)
        assertTrue(sink.sent.isEmpty())
    }

    @Test
    fun `a failed queue write reports an error instead of claiming success`() =
        runBlocking {
            val sink = FakeSink(returnsNull = true)
            val model = viewModel(sink)
            val finished = CompletableDeferred<Unit>()
            val job = launch { model.finished.collect { finished.complete(Unit) } }

            model.onFinalTranscript("hello there")
            assertEquals(PttPhase.ERROR, model.state.value.phase)
            assertEquals(PttError.FAILED, model.state.value.error)
            assertFalse(model.state.value.sending)
            dispatcher.scheduler.advanceTimeBy(2_000)
            kotlinx.coroutines.withTimeout(2_000) { finished.await() }
            job.cancel()
        }

    @Test
    fun `without permission the overlay asks for it and starts nothing`() {
        val sink = FakeSink()
        val model = viewModel(sink)
        model.onEntered(hasPermission = false)
        assertEquals(PttPhase.NEED_PERMISSION, model.state.value.phase)
        assertTrue(sink.sent.isEmpty())
    }

    @Test
    fun `denying the permission shows an error and finishes`() =
        runBlocking {
            val model = viewModel(FakeSink())
            val finished = CompletableDeferred<Unit>()
            val job = launch { model.finished.collect { finished.complete(Unit) } }

            model.onEntered(false)
            model.onPermissionDenied()

            assertEquals(PttError.UNAVAILABLE, model.state.value.error)
            dispatcher.scheduler.advanceTimeBy(2_000)
            kotlinx.coroutines.withTimeout(2_000) { finished.await() }
            job.cancel()
            assertFalse(model.state.value.sending)
        }

    @Test
    fun `transcript action classifies empty, long and valid text`() {
        assertEquals(PttAction.NoSpeech, pttTranscriptAction("  ", 10))
        assertEquals(PttAction.TooLong, pttTranscriptAction("abcdefghijk", 10))
        assertEquals(PttAction.Send("hello"), pttTranscriptAction("  hello  ", 10))
    }

    @Test
    fun `tap to play is a one-shot signal`() {
        val signal = TapToPlaySignal()
        assertFalse(signal.consume())
        signal.request()
        assertTrue(signal.consume())
        assertFalse(signal.consume())
    }

    @Test
    fun `lock-screen PTT accepts only the launcher entry`() {
        val launcher = setOf(Intent.CATEGORY_LAUNCHER)
        assertTrue(pttEntryAllowed(Intent.ACTION_MAIN, launcher, keyguardLocked = true))
        assertFalse(pttEntryAllowed("com.macjuu.nanoclawtalk.action.PTT", null, keyguardLocked = true))
        assertFalse(pttEntryAllowed(Intent.ACTION_VIEW, setOf(Intent.CATEGORY_BROWSABLE), keyguardLocked = true))
        // Unlocked: every entry point is fine.
        assertTrue(pttEntryAllowed("com.macjuu.nanoclawtalk.action.PTT", null, keyguardLocked = false))
    }

    @Test
    fun `only the launcher entry auto-starts listening`() {
        val launcher = setOf(Intent.CATEGORY_LAUNCHER)
        assertTrue(pttAutoStartAllowed(Intent.ACTION_MAIN, launcher))
        assertFalse(pttAutoStartAllowed("com.macjuu.nanoclawtalk.action.PTT", null))
        assertFalse(pttAutoStartAllowed(Intent.ACTION_VIEW, setOf(Intent.CATEGORY_BROWSABLE)))
        assertFalse(pttAutoStartAllowed(Intent.ACTION_MAIN, null))
    }

    @Test
    fun `a non-launcher entry waits in READY and starts listening only on tap`() {
        val model = viewModel(FakeSink())
        model.onEntered(hasPermission = true, autoStart = false)
        assertEquals(PttPhase.READY, model.state.value.phase)

        model.startListening()

        assertEquals(PttPhase.LISTENING, model.state.value.phase)
    }

    @Test
    fun `a non-launcher entry without permission asks for it before waiting to talk`() {
        val model = viewModel(FakeSink())
        model.onEntered(hasPermission = false, autoStart = false)
        assertEquals(PttPhase.NEED_PERMISSION, model.state.value.phase)
    }
}
