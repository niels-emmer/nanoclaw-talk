package com.macjuu.nanoclawtalk.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.macjuu.nanoclawtalk.data.ThreadRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * An answer button on the question notification: posts the chosen option to the host without
 * opening the app. Not exported, so only this app can send it, and it answers only the
 * question that is still open ([ThreadRepository.answerIfOpen]) — a stale notification button
 * is dropped without a request. The notification is cleared only when the host took the
 * answer, so a failed answer leaves the buttons in place to tap again.
 */
@AndroidEntryPoint
class AnswerReceiver : BroadcastReceiver() {
    @Inject
    lateinit var repository: ThreadRepository

    @Inject
    lateinit var notifier: ReplyNotifier

    override fun onReceive(
        context: Context,
        intent: Intent?,
    ) {
        if (intent?.action != ACTION_ANSWER) return
        val questionId = intent.getStringExtra(EXTRA_QUESTION_ID) ?: return
        val value = intent.getStringExtra(EXTRA_VALUE) ?: return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (repository.answerIfOpen(questionId, value)) notifier.cancel()
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_ANSWER = "com.macjuu.nanoclawtalk.action.ANSWER_QUESTION"
        const val EXTRA_QUESTION_ID = "question_id"
        const val EXTRA_VALUE = "value"
    }
}
