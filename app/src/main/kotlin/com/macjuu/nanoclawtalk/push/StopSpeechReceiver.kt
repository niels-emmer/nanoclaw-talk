package com.macjuu.nanoclawtalk.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.macjuu.nanoclawtalk.voice.VoiceSpeaker
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** "Stop speaking" action on the opaque reply notification. Not exported. */
@AndroidEntryPoint
class StopSpeechReceiver : BroadcastReceiver() {
    @Inject
    lateinit var speaker: VoiceSpeaker

    @Inject
    lateinit var notifier: ReplyNotifier

    override fun onReceive(
        context: Context,
        intent: Intent?,
    ) {
        if (intent?.action != ACTION_STOP_SPEECH) return
        speaker.stop()
        notifier.cancel()
        PushDiagnostics.update { it.copy(lastOutcome = "stopped") }
    }

    companion object {
        const val ACTION_STOP_SPEECH = "com.macjuu.nanoclawtalk.action.STOP_SPEECH"
    }
}
