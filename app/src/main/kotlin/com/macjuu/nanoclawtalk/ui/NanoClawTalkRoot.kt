package com.macjuu.nanoclawtalk.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.macjuu.nanoclawtalk.diagnostics.DiagnosticsScreen
import com.macjuu.nanoclawtalk.settings.SettingsScreen
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

private enum class RootDestination { CONVERSATION, SETTINGS, DIAGNOSTICS }

/**
 * Three screens and a state switch — the app has no routes worth a navigation
 * library yet. `openConversationRequests` is the deep-link channel
 * (`nanoclawtalk://open`): it only switches the screen; the conversation's resume
 * hook does the cursor replay.
 */
@Composable
fun NanoClawTalkRoot(openConversationRequests: Flow<Unit> = emptyFlow()) {
    var destination by rememberSaveable { mutableStateOf(RootDestination.CONVERSATION) }
    val goToConversation = { destination = RootDestination.CONVERSATION }
    if (destination != RootDestination.CONVERSATION) {
        BackHandler(onBack = goToConversation)
    }
    LaunchedEffect(openConversationRequests) {
        openConversationRequests.collect { destination = RootDestination.CONVERSATION }
    }
    when (destination) {
        RootDestination.CONVERSATION -> {
            ConversationScreen(
                onOpenSettings = { destination = RootDestination.SETTINGS },
                onOpenDiagnostics = { destination = RootDestination.DIAGNOSTICS },
            )
        }

        RootDestination.SETTINGS -> {
            SettingsScreen(onBack = goToConversation)
        }

        RootDestination.DIAGNOSTICS -> {
            DiagnosticsScreen(onBack = goToConversation)
        }
    }
}
