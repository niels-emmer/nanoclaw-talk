package com.macjuu.nanoclawtalk

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.macjuu.nanoclawtalk.push.PushManager
import com.macjuu.nanoclawtalk.push.TapToPlaySignal
import com.macjuu.nanoclawtalk.settings.SettingsRepository
import com.macjuu.nanoclawtalk.settings.ThemeMode
import com.macjuu.nanoclawtalk.ui.DeepLinkBus
import com.macjuu.nanoclawtalk.ui.NanoClawTalkRoot
import com.macjuu.nanoclawtalk.ui.ShareTarget
import com.macjuu.nanoclawtalk.ui.SharedContent
import com.macjuu.nanoclawtalk.ui.theme.NanoClawTalkTheme
import dagger.hilt.android.AndroidEntryPoint
import java.io.File
import java.util.UUID
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var deepLinkBus: DeepLinkBus

    @Inject
    lateinit var pushManager: PushManager

    @Inject
    lateinit var tapToPlaySignal: TapToPlaySignal

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var shareTarget: ShareTarget

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        requestNotificationPermissionIfNeeded()
        setContent {
            val themeMode by settingsRepository.themeMode.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
            val focusComposer by deepLinkBus.composerFocus.collectAsStateWithLifecycle()
            val openCamera by deepLinkBus.cameraRequest.collectAsStateWithLifecycle()
            val darkTheme =
                when (themeMode) {
                    ThemeMode.SYSTEM -> isSystemInDarkTheme()
                    ThemeMode.LIGHT -> false
                    ThemeMode.DARK -> true
                }
            NanoClawTalkTheme(darkTheme = darkTheme) {
                NanoClawTalkRoot(
                    openConversationRequests = deepLinkBus.opens,
                    focusComposer = focusComposer,
                    onFocusComposerConsumed = deepLinkBus::consumeComposerFocus,
                    openCamera = openCamera,
                    onOpenCameraConsumed = deepLinkBus::consumeCamera,
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Keep the UnifiedPush registration fresh (the connector recommends re-registering on
        // every app start) and re-send a stored endpoint if the host has not confirmed it.
        pushManager.ensureRegistered(this)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted =
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        if (!granted) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_NOTIFICATIONS,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /**
     * `nanoclawtalk://open` (the ntfy ping's click URL) only asks for the conversation screen;
     * a share-sheet send hands its content to the conversation and opens it. The PTT overlay
     * appends `?act=compose` (focus the composer) or `?act=camera` (start a photo turn).
     */
    private fun handleIntent(intent: Intent?) {
        val data = intent?.data
        if (intent?.action == Intent.ACTION_VIEW && data?.scheme == "nanoclawtalk" && data.host == "open") {
            deepLinkBus.openConversation()
            when (data.getQueryParameter("act")) {
                "compose" -> deepLinkBus.requestComposerFocus()

                "camera" -> deepLinkBus.requestCamera()

                // One-shot tap-to-play: speak the latest unspoken reply on the next resume when
                // the push was missed or suppressed (silent mode).
                else -> tapToPlaySignal.request()
            }
        }
        if (intent?.action == Intent.ACTION_SEND) handleShare(intent)
    }

    /**
     * ACTION_SEND: shared text (or a link) goes to the composer, a shared image is copied into
     * our cache and queued as a photo turn with the shared text as its caption. Only the types
     * the manifest filter declares (plain text and image types) can reach this activity.
     */
    private fun handleShare(intent: Intent) {
        val caption =
            intent
                .getCharSequenceExtra(Intent.EXTRA_TEXT)
                ?.toString()
                ?.trim()
                .orEmpty()
        val stream = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        val shared =
            if (stream != null) {
                copySharedImage(stream)?.let { SharedContent.Image(it.absolutePath, caption) }
            } else if (caption.isNotEmpty()) {
                SharedContent.Text(caption)
            } else {
                null
            }
        if (shared != null) {
            shareTarget.share(shared)
            deepLinkBus.openConversation()
        }
    }

    /** Copy a shared image into the cache, refusing anything over the cap. Null on failure. */
    private fun copySharedImage(uri: Uri): File? {
        val dir = File(cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "share-${UUID.randomUUID()}.img")
        return try {
            val input = contentResolver.openInputStream(uri) ?: return null
            input.use { source ->
                file.outputStream().use { sink ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = source.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_SHARED_BYTES) {
                            file.delete()
                            return null
                        }
                        sink.write(buffer, 0, read)
                    }
                }
            }
            if (file.length() > 0) file else file.delete().let { null }
        } catch (_: Exception) {
            file.delete()
            null
        }
    }

    private companion object {
        const val REQUEST_NOTIFICATIONS = 1

        /** The shared image cap before compression; the compressor re-encodes it far smaller. */
        const val MAX_SHARED_BYTES = 20L * 1024 * 1024
    }
}
