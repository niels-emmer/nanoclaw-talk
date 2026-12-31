package com.macjuu.nanoclawtalk.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.macjuu.nanoclawtalk.MainActivity
import com.macjuu.nanoclawtalk.R
import com.macjuu.nanoclawtalk.data.ChatQuestion
import com.macjuu.nanoclawtalk.data.ReplyRow
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Replies the user has not seen yet: replies newer than the last seq the conversation screen
 * showed ([PushStateStore.lastSeenSeqOnce]). It is the notification's unread count and badge.
 */
internal fun unreadReplyCount(
    replies: List<ReplyRow>,
    seenSeq: Long,
): Int = replies.count { it.seq > seenSeq }

/**
 * The app's own notification after a push wake: an opaque reply ping (fixed text only, a deep
 * link back to the conversation, a "Stop speaking" action and the unread count as its badge
 * number), or — when the agent is waiting on a question — the question with one answer button
 * per option, so it can be answered without opening the app. The ntfy payload itself stays
 * opaque; this is composed locally from the synced thread.
 */
@Singleton
class ReplyNotifier
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        fun notifyReply(
            syncFailed: Boolean,
            question: ChatQuestion? = null,
            unread: Int = 0,
        ) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            ensureChannel(manager)
            val openIntent =
                Intent(context, MainActivity::class.java).apply {
                    action = Intent.ACTION_VIEW
                    data = Uri.parse("nanoclawtalk://open")
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
            val contentIntent =
                PendingIntent.getActivity(
                    context,
                    0,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            val builder =
                NotificationCompat
                    .Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentIntent(contentIntent)
                    .setAutoCancel(true)
            if (question != null) {
                builder
                    .setContentTitle(question.title.ifBlank { context.getString(R.string.app_name) })
                    .setContentText(question.text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(question.text))
                    // The question and its options stay off the lock screen: a locked device
                    // shows only the redacted public version.
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    .setPublicVersion(
                        NotificationCompat
                            .Builder(context, CHANNEL_ID)
                            .setSmallIcon(R.drawable.ic_notification)
                            .setContentTitle(context.getString(R.string.app_name))
                            .setContentText(context.getString(R.string.question_notification_public))
                            .setContentIntent(contentIntent)
                            .build(),
                    )
                question.options.forEachIndexed { index, option ->
                    builder.addAction(
                        NotificationCompat.Action
                            .Builder(
                                R.drawable.ic_notification,
                                option.label,
                                answerPending(question.questionId, option.value, index),
                            ).build(),
                    )
                }
            } else {
                val stopIntent =
                    Intent(context, StopSpeechReceiver::class.java).apply {
                        action = StopSpeechReceiver.ACTION_STOP_SPEECH
                    }
                val stopPending =
                    PendingIntent.getBroadcast(
                        context,
                        1,
                        stopIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                val text =
                    if (!syncFailed && unread > 1) {
                        // More than one reply since the user last looked at the thread.
                        context.resources.getQuantityString(R.plurals.reply_notification_many, unread, unread)
                    } else {
                        context.getString(
                            if (syncFailed) R.string.reply_notification_retry else R.string.reply_notification_text,
                        )
                    }
                // Direct reply: the typed text is posted to the host as a normal turn without
                // opening the app ([ReplyReceiver]).
                val replyPending =
                    PendingIntent.getBroadcast(
                        context,
                        2,
                        Intent(context, ReplyReceiver::class.java).apply { action = ReplyReceiver.ACTION_REPLY },
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                val remoteInput =
                    RemoteInput
                        .Builder(KEY_REPLY_TEXT)
                        .setLabel(context.getString(R.string.conversation_input_hint))
                        .build()
                builder
                    .setContentTitle(context.getString(R.string.app_name))
                    .setContentText(text)
                    .addAction(
                        NotificationCompat.Action
                            .Builder(0, context.getString(R.string.reply_notification_reply), replyPending)
                            .addRemoteInput(remoteInput)
                            .setAllowGeneratedReplies(true)
                            .build(),
                    ).addAction(
                        NotificationCompat.Action
                            .Builder(
                                0,
                                context.getString(R.string.reply_notification_stop),
                                stopPending,
                            ).build(),
                    )
                // The unread count is the notification's badge number (launcher badge + status bar).
                if (!syncFailed && unread > 0) builder.setNumber(unread)
            }
            try {
                NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
            } catch (_: SecurityException) {
                // POST_NOTIFICATIONS not granted: speech, when allowed, is still the signal.
            }
        }

        /** An answer button's pending intent: a broadcast to [AnswerReceiver], no activity. */
        private fun answerPending(
            questionId: String,
            value: String,
            index: Int,
        ): PendingIntent {
            val intent =
                Intent(context, AnswerReceiver::class.java).apply {
                    action = AnswerReceiver.ACTION_ANSWER
                    putExtra(AnswerReceiver.EXTRA_QUESTION_ID, questionId)
                    putExtra(AnswerReceiver.EXTRA_VALUE, value)
                }
            return PendingIntent.getBroadcast(
                context,
                100 + index,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        fun cancel() {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        }

        private fun ensureChannel(manager: NotificationManager) {
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel =
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.reply_notification_channel),
                    NotificationManager.IMPORTANCE_HIGH,
                )
            manager.createNotificationChannel(channel)
        }

        companion object {
            /** The RemoteInput key the direct-reply action carries its text under. */
            const val KEY_REPLY_TEXT = "reply_text"
            private const val CHANNEL_ID = "replies"
            private const val NOTIFICATION_ID = 42
        }
    }
