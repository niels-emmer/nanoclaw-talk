package com.macjuu.nanoclawtalk

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.macjuu.nanoclawtalk.ui.DeepLinkBus
import com.macjuu.nanoclawtalk.ui.NanoClawTalkRoot
import com.macjuu.nanoclawtalk.ui.theme.NanoClawTalkTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var deepLinkBus: DeepLinkBus

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        setContent {
            NanoClawTalkTheme {
                NanoClawTalkRoot(openConversationRequests = deepLinkBus.opens)
            }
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
}
