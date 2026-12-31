package com.macjuu.nanoclawtalk.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.macjuu.nanoclawtalk.data.ThreadRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The direct-reply action on the new-reply notification: the text typed in the shade becomes a
 * normal turn through the same outbox as the composer (same idempotency key, offline-safe),
 * without opening the app. Not exported; the text comes only from the RemoteInput.
 */
@AndroidEntryPoint
class ReplyReceiver : BroadcastReceiver() {
    @Inject
    lateinit var repository: ThreadRepository

    @Inject
    lateinit var notifier: ReplyNotifier

    override fun onReceive(
        context: Context,
        intent: Intent?,
    ) {
        if (intent?.action != ACTION_REPLY) return
        val text =
            RemoteInput
                .getResultsFromIntent(intent)
                ?.getCharSequence(ReplyNotifier.KEY_REPLY_TEXT)
                ?.toString()
                ?.trim()
        if (text.isNullOrEmpty()) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // Queueing is enough: the outbox schedules the send (and retries it).
                if (repository.send(text) != null) notifier.cancel()
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_REPLY = "com.macjuu.nanoclawtalk.action.REPLY"
    }
}
