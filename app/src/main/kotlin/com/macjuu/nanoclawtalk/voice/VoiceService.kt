package com.macjuu.nanoclawtalk.voice

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.macjuu.nanoclawtalk.R

/**
 * Foreground service with two strictly scoped types, each held only while it is doing work:
 *
 * - `microphone` — speech recognition is actively listening (started on tap-to-talk, stopped
 *   the moment the recognizer finishes or is cancelled);
 * - `mediaPlayback` — a reply is being spoken (stopped when the utterance ends).
 *
 * Nothing keeps the service alive while waiting for the agent — the host's ntfy ping is the
 * wakeup path instead. Never hold dataSync/mediaProcessing across a turn.
 */
class VoiceService : Service() {
    private var micActive = false
    private var playbackActive = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        when (intent?.action) {
            ACTION_START_MIC -> {
                micActive = true
                publishForeground()
            }

            ACTION_STOP_MIC -> {
                micActive = false
                afterChange()
            }

            ACTION_START_PLAYBACK -> {
                playbackActive = true
                publishForeground()
            }

            ACTION_STOP_PLAYBACK -> {
                playbackActive = false
                afterChange()
            }

            else -> {
                stopEverything()
            }
        }
        return START_NOT_STICKY
    }

    private fun afterChange() {
        if (micActive || playbackActive) publishForeground() else stopEverything()
    }

    private fun publishForeground() {
        ensureChannel()
        var type = 0
        if (micActive) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (playbackActive) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        val label =
            when {
                micActive && playbackActive -> getString(R.string.voice_notification_both)
                micActive -> getString(R.string.voice_notification_listening)
                else -> getString(R.string.voice_notification_speaking)
            }
        val notification =
            NotificationCompat
                .Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(label)
                .setOngoing(true)
                .setSilent(true)
                .build()
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        VoiceDiagnostics.noteForeground(microphoneActive = micActive, playbackActive = playbackActive)
    }

    private fun stopEverything() {
        micActive = false
        playbackActive = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        VoiceDiagnostics.noteForeground(microphoneActive = false, playbackActive = false)
        stopSelf()
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel =
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.voice_notification_channel),
                NotificationManager.IMPORTANCE_LOW,
            )
        channel.setShowBadge(false)
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "voice"
        private const val NOTIFICATION_ID = 41

        const val ACTION_START_MIC = "com.macjuu.nanoclawtalk.action.START_MIC"
        const val ACTION_STOP_MIC = "com.macjuu.nanoclawtalk.action.STOP_MIC"
        const val ACTION_START_PLAYBACK = "com.macjuu.nanoclawtalk.action.START_PLAYBACK"
        const val ACTION_STOP_PLAYBACK = "com.macjuu.nanoclawtalk.action.STOP_PLAYBACK"

        fun startMic(context: Context) = start(context, ACTION_START_MIC, foreground = true)

        fun stopMic(context: Context) = start(context, ACTION_STOP_MIC, foreground = false)

        fun startPlayback(context: Context) = start(context, ACTION_START_PLAYBACK, foreground = true)

        fun stopPlayback(context: Context) = start(context, ACTION_STOP_PLAYBACK, foreground = false)

        private fun start(
            context: Context,
            action: String,
            foreground: Boolean,
        ) {
            val intent = Intent(context, VoiceService::class.java).setAction(action)
            try {
                if (foreground) {
                    ContextCompat.startForegroundService(context, intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: IllegalStateException) {
                // Background-start restrictions: the caller (app in foreground) cannot get here;
                // record the refusal (no content) so Diagnostics shows it.
                VoiceDiagnostics.noteForegroundRefused()
            }
        }
    }
}
