package com.macjuu.nanoclawtalk.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.macjuu.nanoclawtalk.R
import com.macjuu.nanoclawtalk.diagnostics.DiagnosticsScreen
import com.macjuu.nanoclawtalk.settings.SettingsScreen
import com.macjuu.nanoclawtalk.ui.theme.AppTheme
import com.macjuu.nanoclawtalk.ui.theme.Spacing
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

private enum class RootDestination { CONVERSATION, SETTINGS, DIAGNOSTICS }

/**
 * Three screens and a state switch — the app has no routes worth a navigation library yet.
 * `openConversationRequests` is the deep-link channel (`nanoclawtalk://open`): it only switches
 * the screen; the conversation's resume hook does the cursor replay. Saving settings returns to
 * the conversation and shows a snackbar.
 */
@Composable
fun NanoClawTalkRoot(
    openConversationRequests: Flow<Unit> = emptyFlow(),
    focusComposer: Boolean = false,
    onFocusComposerConsumed: () -> Unit = {},
    openCamera: Boolean = false,
    onOpenCameraConsumed: () -> Unit = {},
) {
    var destination by rememberSaveable { mutableStateOf(RootDestination.CONVERSATION) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val savedText = stringResource(R.string.settings_saved)
    val goToConversation = { destination = RootDestination.CONVERSATION }
    if (destination != RootDestination.CONVERSATION) {
        BackHandler(onBack = goToConversation)
    }
    LaunchedEffect(openConversationRequests) {
        openConversationRequests.collect { destination = RootDestination.CONVERSATION }
    }
    // The PTT overlay's keyboard and camera buttons arrive through nanoclawtalk://open?act=…
    LaunchedEffect(focusComposer) {
        if (focusComposer) destination = RootDestination.CONVERSATION
    }
    LaunchedEffect(openCamera) {
        if (openCamera) destination = RootDestination.CONVERSATION
    }
    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = destination,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
            label = "root",
        ) { current ->
            when (current) {
                RootDestination.CONVERSATION -> {
                    ConversationScreen(
                        onOpenSettings = { destination = RootDestination.SETTINGS },
                        onOpenDiagnostics = { destination = RootDestination.DIAGNOSTICS },
                        focusComposer = focusComposer,
                        onFocusComposerConsumed = onFocusComposerConsumed,
                        openCamera = openCamera,
                        onOpenCameraConsumed = onOpenCameraConsumed,
                    )
                }

                RootDestination.SETTINGS -> {
                    SettingsScreen(
                        onBack = goToConversation,
                        onSaved = {
                            destination = RootDestination.CONVERSATION
                            scope.launch { snackbarHostState.showSnackbar(savedText) }
                        },
                        onOpenDiagnostics = { destination = RootDestination.DIAGNOSTICS },
                    )
                }

                RootDestination.DIAGNOSTICS -> {
                    DiagnosticsScreen(onBack = goToConversation)
                }
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(Spacing.lg),
        ) { data ->
            Snackbar(
                snackbarData = data,
                containerColor = AppTheme.colors.savedSnackbar,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            )
        }
    }
}
