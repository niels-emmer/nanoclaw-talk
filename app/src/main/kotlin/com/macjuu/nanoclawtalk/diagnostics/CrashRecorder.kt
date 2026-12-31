package com.macjuu.nanoclawtalk.diagnostics

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.macjuu.nanoclawtalk.BuildConfig
import com.macjuu.nanoclawtalk.R
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant

/**
 * Records an uncaught exception before the process dies: the stack goes to
 * `filesDir/crash/last-crash.txt`, to `Downloads/nanoclawtalk-crash.txt` (MediaStore — no
 * storage permission on API 29+) and into a notification, then the previous handler runs as
 * before. This is the adb-free way to report a launch crash: the user copies the Downloads
 * file or the notification. No message text, token or content is included — only the stack.
 */
object CrashRecorder {
    private const val DOWNLOAD_NAME = "nanoclawtalk-crash.txt"
    private const val CHANNEL_ID = "crash"
    private const val NOTIFICATION_ID = 0x0C0A

    /** Installs the process-wide handler (chains to whatever was installed before). */
    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { record(app, format(thread, error)) }
            previous?.uncaughtException(thread, error)
        }
    }

    /** The text written to the crash files and shown in the notification's big text. */
    internal fun format(
        thread: Thread,
        error: Throwable,
        now: Instant = Instant.now(),
    ): String {
        val stack = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
        return buildString {
            appendLine("NanoClaw Talk ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) crash")
            appendLine("time: $now")
            appendLine("thread: ${thread.name}")
            append(stack)
        }
    }

    private fun record(
        context: Context,
        text: String,
    ) {
        runCatching {
            val file = File(context.filesDir, "crash/last-crash.txt")
            file.parentFile?.mkdirs()
            file.writeText(text)
        }
        runCatching { writeToDownloads(context, text) }
        runCatching { notify(context, text) }
    }

    private fun writeToDownloads(
        context: Context,
        text: String,
    ) {
        val resolver = context.contentResolver
        // Replace our previous file when we own it; a leftover row another app owns is left
        // alone and MediaStore adds a suffix.
        runCatching {
            resolver.delete(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                "${MediaStore.Downloads.DISPLAY_NAME}=?",
                arrayOf(DOWNLOAD_NAME),
            )
        }
        val pending =
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, DOWNLOAD_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, pending) ?: return
        try {
            resolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
    }

    private fun notify(
        context: Context,
        text: String,
    ) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.crash_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
        val notification =
            NotificationCompat
                .Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.crash_notification_title))
                .setContentText(context.getString(R.string.crash_notification_text))
                .setStyle(
                    NotificationCompat.BigTextStyle().bigText(
                        context.getString(R.string.crash_notification_text) + "\n\n" + text.take(1500),
                    ),
                ).setAutoCancel(true)
                .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted — the Downloads file is still written.
        }
    }
}
