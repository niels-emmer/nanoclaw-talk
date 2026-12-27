package com.macjuu.nanoclawtalk

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.macjuu.nanoclawtalk.push.PushManager
import com.macjuu.nanoclawtalk.ui.DeepLinkBus
import com.macjuu.nanoclawtalk.ui.NanoClawTalkRoot
import com.macjuu.nanoclawtalk.ui.theme.NanoClawTalkTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var deepLinkBus: DeepLinkBus

    @Inject
    lateinit var pushManager: PushManager

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        requestNotificationPermissionIfNeeded()
        setContent {
            NanoClawTalkTheme {
                NanoClawTalkRoot(openConversationRequests = deepLinkBus.opens)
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

    /** `nanoclawtalk://open` (the ntfy ping's click URL) only asks for the conversation screen. */
    private fun handleIntent(intent: Intent?) {
        val data = intent?.data
        if (intent?.action == Intent.ACTION_VIEW && data?.scheme == "nanoclawtalk" && data.host == "open") {
            deepLinkBus.openConversation()
        }
    }

    private companion object {
        const val REQUEST_NOTIFICATIONS = 1
    }
}
