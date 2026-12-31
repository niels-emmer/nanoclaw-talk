package com.macjuu.nanoclawtalk.ptt

import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.macjuu.nanoclawtalk.MainActivity
import com.macjuu.nanoclawtalk.ui.theme.NanoClawTalkTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

/**
 * Lock-screen PTT is allowed only for the standard launcher entry (ACTION_MAIN + LAUNCHER —
 * what the hardware trigger / Good Lock "Open app → Talk" fires). A third-party explicit
 * intent (action.PTT or the deep link) while the device is locked is refused, so no app can
 * start a microphone capture on a locked phone.
 */
internal fun pttEntryAllowed(
    action: String?,
    categories: Set<String>?,
    keyguardLocked: Boolean,
): Boolean {
    if (!keyguardLocked) return true
    return isLauncherEntry(action, categories)
}

/**
 * Only the standard launcher entry (the Talk launcher alias, the static shortcut, or a
 * hardware-key routine pointing at Talk) starts listening as soon as the overlay opens.
 * Any other entry — `action.PTT`, `nanoclawtalk://ptt`, a third-party intent — waits for a
 * tap in [PttPhase.READY], so an app that fires an explicit intent cannot silently record
 * and send speech.
 */
internal fun pttAutoStartAllowed(
    action: String?,
    categories: Set<String>?,
): Boolean = isLauncherEntry(action, categories)

private fun isLauncherEntry(
    action: String?,
    categories: Set<String>?,
): Boolean = action == Intent.ACTION_MAIN && categories?.contains(Intent.CATEGORY_LAUNCHER) == true

/**
 * Hardware-key PTT overlay: listens immediately for the launcher entry ("Talk" alias, the
 * static shortcut, a hardware routine), auto-stops on silence, sends the transcript through
 * the normal queue and finishes. The `com.macjuu.nanoclawtalk.action.PTT` action and
 * `nanoclawtalk://ptt` open the same overlay but wait for a tap to talk.
 *
 * `showWhenLocked` + `turnScreenOn=false`: the launcher entry works from the lock screen while
 * the screen stays dark. No editing step; no draft touches the conversation composer.
 */
@AndroidEntryPoint
class PttActivity : ComponentActivity() {
    private val viewModel: PttViewModel by viewModels()

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) viewModel.onPermissionGranted() else viewModel.onPermissionDenied()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        val keyguardLocked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        if (!pttEntryAllowed(intent?.action, intent?.categories, keyguardLocked)) {
            // Explicit third-party intents (action.PTT / nanoclawtalk://ptt) must not open
            // the overlay while the device is locked; the launcher "Talk" entry (hardware
            // trigger / Good Lock pick) is allowed because the user invoked it physically.
            super.onCreate(savedInstanceState)
            finish()
            return
        }
        val autoStart = pttAutoStartAllowed(intent?.action, intent?.categories)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            NanoClawTalkTheme {
                val state by viewModel.state.collectAsStateWithLifecycle()
                BackHandler { viewModel.cancel() }
                PttScreenContent(
                    state = state,
                    onAllowMicrophone = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                    onStop = viewModel::finishEarly,
                    onCancel = viewModel::cancel,
                    onStart = viewModel::startListening,
                    onOpenComposer = { handOff("compose") },
                    onTakePhoto = { handOff("camera") },
                )
            }
        }
        lifecycleScope.launch {
            viewModel.finished.collect {
                confirmHaptic()
                finishAndRemoveTask()
            }
        }
        val granted =
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        viewModel.onEntered(granted, autoStart)
    }

    /**
     * Leaving the overlay while it is listening (home, another app, screen off) cancels the
     * recording instead of leaving the recognizer and the microphone service running.
     * The permission dialog pauses for NEED_PERMISSION, so it is not affected.
     */
    override fun onStop() {
        super.onStop()
        if (viewModel.state.value.phase == PttPhase.LISTENING) viewModel.cancel()
    }

    /** A second trigger while the overlay is open dismisses the current session. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.cancel()
    }

    /**
     * The keyboard and camera buttons leave the voice overlay without sending the transcript:
     * the full app opens on its conversation with the composer focused (`compose`) or starts
     * the camera and sends the capture as a photo turn (`camera`). The request rides the
     * existing `nanoclawtalk://open` deep link as `?act=`, which [MainActivity] reads.
     */
    private fun handOff(action: String) {
        val intent =
            Intent(this, MainActivity::class.java).apply {
                this.action = Intent.ACTION_VIEW
                data = Uri.parse("nanoclawtalk://open?act=$action")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        try {
            startActivity(intent)
        } catch (_: RuntimeException) {
            // No activity to start: fall back to chat rather than leaving a dead overlay.
            viewModel.cancel()
            return
        }
        viewModel.cancel()
    }

    private fun confirmHaptic() {
        try {
            window.decorView.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        } catch (_: RuntimeException) {
            // Haptics are best-effort.
        }
    }
}
