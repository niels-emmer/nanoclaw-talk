package com.macjuu.nanoclawtalk.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.macjuu.nanoclawtalk.MainActivity
import com.macjuu.nanoclawtalk.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Our own opaque reply notification: fixed text only (no reply content), a deep link back to
 * the conversation and a "Stop speaking" action. Shown after a push wake whether or not the
 * reply was spoken (silent mode, sync failure).
 */
@Singleton
class ReplyNotifier
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        fun notifyReply(syncFailed: Boolean) {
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
                context.getString(
                    if (syncFailed) R.string.reply_notification_retry else R.string.reply_notification_text,
                )
            val notification =
                NotificationCompat
                    .Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(context.getString(R.string.app_name))
                    .setContentText(text)
                    .setContentIntent(contentIntent)
                    .setAutoCancel(true)
                    .addAction(
                        NotificationCompat.Action
                            .Builder(
                                0,
                                context.getString(R.string.reply_notification_stop),
                                stopPending,
                            ).build(),
                    ).build()
            try {
                NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            } catch (_: SecurityException) {
                // POST_NOTIFICATIONS not granted: speech, when allowed, is still the signal.
            }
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

        private companion object {
            const val CHANNEL_ID = "replies"
            const val NOTIFICATION_ID = 42
        }
    }
