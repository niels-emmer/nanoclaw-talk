package com.macjuu.nanoclawtalk.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.macjuu.nanoclawtalk.diagnostics.DiagnosticsScreen
import com.macjuu.nanoclawtalk.settings.SettingsScreen

private enum class RootDestination { CONVERSATION, SETTINGS, DIAGNOSTICS }

/**
 * Three screens and a state switch — the app has no routes worth a navigation
 * library yet. The slice that adds the conversation list introduces one.
 */
@Composable
fun NanoClawTalkRoot() {
    var destination by rememberSaveable { mutableStateOf(RootDestination.CONVERSATION) }
    val goToConversation = { destination = RootDestination.CONVERSATION }
    if (destination != RootDestination.CONVERSATION) {
        BackHandler(onBack = goToConversation)
    }
    when (destination) {
        RootDestination.CONVERSATION -> {
            ConversationPlaceholderScreen(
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
