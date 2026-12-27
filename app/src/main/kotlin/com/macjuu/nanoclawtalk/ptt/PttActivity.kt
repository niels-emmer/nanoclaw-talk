package com.macjuu.nanoclawtalk.ptt

import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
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
import com.macjuu.nanoclawtalk.ui.theme.NanoClawTalkTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

/**
 * Lock-screen PTT is allowed only for the standard launcher entry (ACTION_MAIN + LAUNCHER —
 * what the hardware trigger / Good Lock "Open app → Talk" fires). A third-party explicit
 * intent (action.PTT or the deep link) while the device is locked is refused, so no app can
 * start a silent microphone capture on a locked phone.
 */
internal fun pttEntryAllowed(
    action: String?,
    categories: Set<String>?,
    keyguardLocked: Boolean,
): Boolean {
    if (!keyguardLocked) return true
    return action == Intent.ACTION_MAIN && categories?.contains(Intent.CATEGORY_LAUNCHER) == true
}

/**
 * Hardware-key PTT overlay: listens immediately, auto-stops on silence, sends the transcript
 * through the normal queue and finishes. Exported for the "Talk" launcher alias, the `ptt`
 * static shortcut, the `com.macjuu.nanoclawtalk.action.PTT` action and `nanoclawtalk://ptt`.
 *
 * `showWhenLocked` + `turnScreenOn=false`: triggers work from the lock screen while the screen
 * stays dark. No editing step; no draft touches the conversation composer.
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
            // Explicit third-party intents (action.PTT / nanoclawtalk://ptt) must not start
            // listening while the device is locked; the launcher "Talk" entry (hardware
            // trigger / Good Lock pick) is allowed because the user invoked it physically.
            super.onCreate(savedInstanceState)
            finish()
            return
        }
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
        viewModel.onEntered(granted)
    }

    private fun confirmHaptic() {
        try {
            window.decorView.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        } catch (_: RuntimeException) {
            // Haptics are best-effort.
        }
    }
}
