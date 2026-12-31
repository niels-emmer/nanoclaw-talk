package com.macjuu.nanoclawtalk.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.macjuu.nanoclawtalk.BuildConfig
import com.macjuu.nanoclawtalk.R
import com.macjuu.nanoclawtalk.ui.components.ScreenTopBar
import com.macjuu.nanoclawtalk.ui.components.SectionCard
import com.macjuu.nanoclawtalk.ui.theme.AppTheme
import com.macjuu.nanoclawtalk.ui.theme.FieldShape
import com.macjuu.nanoclawtalk.ui.theme.MonoLabel
import com.macjuu.nanoclawtalk.ui.theme.Spacing
import java.util.Locale

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onSaved: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(state.saved) {
        if (state.saved) {
            viewModel.consumeSaved()
            onSaved()
        }
    }
    val openSystemTts: () -> Unit = {
        try {
            context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            try {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: RuntimeException) {
                // No settings app reachable; the card's status line is still the answer.
            }
        }
    }
    SettingsScreenContent(
        state = state,
        onBack = {
            viewModel.hideToken()
            onBack()
        },
        onServerUrlChange = viewModel::onServerUrlChange,
        onPublicUrlChange = viewModel::onPublicUrlChange,
        onConnectionModeChange = viewModel::onConnectionModeChange,
        onTokenChange = viewModel::onTokenChange,
        onToggleTokenVisibility = viewModel::toggleTokenVisibility,
        onSave = viewModel::save,
        onTestConnection = viewModel::testConnection,
        onOpenDiagnostics = onOpenDiagnostics,
        onNtfyServerUrlChange = viewModel::onNtfyServerUrlChange,
        onNtfyTopicChange = viewModel::onNtfyTopicChange,
        onNtfyUsernameChange = viewModel::onNtfyUsernameChange,
        onNtfyPasswordChange = viewModel::onNtfyPasswordChange,
        onNtfyTokenChange = viewModel::onNtfyTokenChange,
        onNtfyTest = viewModel::testNotification,
        onNtfySave = viewModel::saveNotifications,
        onNtfyClearPassword = viewModel::clearNtfyPassword,
        onNtfyClearToken = viewModel::clearNtfyToken,
        onThemeModeChange = viewModel::setThemeMode,
        onSpeechRateChange = viewModel::setSpeechRate,
        onSpeakPolicyChange = viewModel::setSpeakPolicy,
        onTtsEngineChange = viewModel::setTtsEngine,
        onOpenSystemTts = openSystemTts,
    )
}

@Composable
internal fun SettingsScreenContent(
    state: SettingsUiState,
    onBack: () -> Unit,
    onServerUrlChange: (String) -> Unit,
    onPublicUrlChange: (String) -> Unit,
    onConnectionModeChange: (ConnectionMode) -> Unit,
    onTokenChange: (String) -> Unit,
    onToggleTokenVisibility: () -> Unit,
    onSave: () -> Unit,
    onTestConnection: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onNtfyServerUrlChange: (String) -> Unit,
    onNtfyTopicChange: (String) -> Unit,
    onNtfyUsernameChange: (String) -> Unit,
    onNtfyPasswordChange: (String) -> Unit,
    onNtfyTokenChange: (String) -> Unit,
    onNtfyTest: () -> Unit,
    onNtfySave: () -> Unit,
    onNtfyClearPassword: () -> Unit,
    onNtfyClearToken: () -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    onSpeakPolicyChange: (SpeakPolicy) -> Unit,
    onTtsEngineChange: (String?) -> Unit,
    onOpenSystemTts: () -> Unit,
    versionLabel: String = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
) {
    val colors = AppTheme.colors
    val fieldShape = FieldShape
    val fieldColors =
        OutlinedTextFieldDefaults.colors(
            focusedContainerColor = colors.fieldBackground,
            unfocusedContainerColor = colors.fieldBackground,
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = colors.fieldBorder,
            cursorColor = MaterialTheme.colorScheme.primary,
        )
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            ScreenTopBar(
                title = stringResource(R.string.settings_title),
                onBack = onBack,
                modifier = Modifier.statusBarsPadding(),
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            ConnectionCard(
                state = state,
                fieldShape = fieldShape,
                fieldColors = fieldColors,
                onServerUrlChange = onServerUrlChange,
                onPublicUrlChange = onPublicUrlChange,
                onConnectionModeChange = onConnectionModeChange,
                onTokenChange = onTokenChange,
                onToggleTokenVisibility = onToggleTokenVisibility,
                onSave = onSave,
                onTestConnection = onTestConnection,
            )
            NotificationsCard(
                state = state.ntfy,
                fieldShape = fieldShape,
                fieldColors = fieldColors,
                onServerUrlChange = onNtfyServerUrlChange,
                onTopicChange = onNtfyTopicChange,
                onUsernameChange = onNtfyUsernameChange,
                onPasswordChange = onNtfyPasswordChange,
                onTokenChange = onNtfyTokenChange,
                onTest = onNtfyTest,
                onSave = onNtfySave,
                onClearPassword = onNtfyClearPassword,
                onClearToken = onNtfyClearToken,
            )
            VoiceCard(
                state = state,
                onSpeechRateChange = onSpeechRateChange,
                onSpeakPolicyChange = onSpeakPolicyChange,
                onTtsEngineChange = onTtsEngineChange,
                onOpenSystemTts = onOpenSystemTts,
            )
            AppearanceCard(themeMode = state.themeMode, onThemeModeChange = onThemeModeChange)
            AboutCard(
                versionLabel = versionLabel,
                onOpenDiagnostics = onOpenDiagnostics,
            )
        }
    }
}

@Composable
private fun ConnectionCard(
    state: SettingsUiState,
    fieldShape: androidx.compose.foundation.shape.RoundedCornerShape,
    fieldColors: androidx.compose.material3.TextFieldColors,
    onServerUrlChange: (String) -> Unit,
    onPublicUrlChange: (String) -> Unit,
    onConnectionModeChange: (ConnectionMode) -> Unit,
    onTokenChange: (String) -> Unit,
    onToggleTokenVisibility: () -> Unit,
    onSave: () -> Unit,
    onTestConnection: () -> Unit,
) {
    val colors = AppTheme.colors
    val usePublic = state.connectionMode == ConnectionMode.PUBLIC
    SectionCard(title = stringResource(R.string.settings_section_connection)) {
        Column(
            modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Text(
                text = stringResource(R.string.settings_connection_method_label).uppercase(),
                style = MonoLabel,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = !usePublic,
                    onClick = { onConnectionModeChange(ConnectionMode.TAILSCALE) },
                    label = { Text(stringResource(R.string.settings_connection_tailscale)) },
                    modifier = Modifier.testTag("connection_mode_tailscale"),
                )
                FilterChip(
                    selected = usePublic,
                    onClick = { onConnectionModeChange(ConnectionMode.PUBLIC) },
                    label = { Text(stringResource(R.string.settings_connection_public)) },
                    modifier = Modifier.testTag("connection_mode_public"),
                )
            }
            // A key on the method resets the field's IME/cursor state when the method (and
            // therefore the URL in the field) switches, instead of carrying it to the other URL.
            key(usePublic) {
                OutlinedTextField(
                    value = if (usePublic) state.publicUrl else state.serverUrl,
                    onValueChange = if (usePublic) onPublicUrlChange else onServerUrlChange,
                    label = {
                        Text(
                            stringResource(
                                if (usePublic) {
                                    R.string.settings_public_url_label
                                } else {
                                    R.string.settings_server_url_label
                                },
                            ),
                        )
                    },
                    placeholder = {
                        Text(
                            stringResource(
                                if (usePublic) R.string.settings_public_url_hint else R.string.settings_server_url_hint,
                            ),
                        )
                    },
                    singleLine = true,
                    isError = state.error != null,
                    supportingText =
                        state.error?.let { error ->
                            {
                                Text(
                                    text = stringResource(error.messageRes()),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    shape = fieldShape,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (usePublic) {
                Text(
                    text = stringResource(R.string.settings_public_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedTextField(
                value = state.tokenInput,
                onValueChange = onTokenChange,
                label = { Text(stringResource(R.string.settings_token_label)) },
                supportingText = {
                    Text(
                        stringResource(
                            if (state.hasToken) {
                                R.string.settings_token_hint_set
                            } else {
                                R.string.settings_token_hint_unset
                            },
                        ),
                    )
                },
                visualTransformation =
                    if (state.tokenVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                trailingIcon = {
                    IconButton(onClick = onToggleTokenVisibility, modifier = Modifier.size(48.dp)) {
                        Icon(
                            painter =
                                painterResource(
                                    if (state.tokenVisible) {
                                        R.drawable.ic_visibility_off
                                    } else {
                                        R.drawable.ic_visibility
                                    },
                                ),
                            contentDescription =
                                stringResource(
                                    if (state.tokenVisible) {
                                        R.string.settings_token_hide
                                    } else {
                                        R.string.settings_token_show
                                    },
                                ),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                singleLine = true,
                shape = fieldShape,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onTestConnection,
                    enabled = !state.testing,
                    modifier = Modifier.weight(1f).testTag("connection_test"),
                ) {
                    Text(
                        stringResource(
                            if (state.testing) {
                                R.string.settings_test_connecting
                            } else {
                                R.string.settings_test_connection
                            },
                        ),
                    )
                }
                Button(
                    onClick = onSave,
                    enabled = !state.saving,
                    modifier = Modifier.weight(1f).testTag("connection_save"),
                ) {
                    Text(
                        stringResource(
                            if (state.saving) R.string.settings_saving else R.string.settings_save,
                        ),
                    )
                }
            }
            state.testResult?.let { result ->
                Text(
                    text = stringResource(result.messageRes()),
                    style = MaterialTheme.typography.bodyMedium,
                    color =
                        if (result == ConnectionTestResult.OK) {
                            colors.statusOkForeground
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                )
            }
        }
    }
}

@Composable
private fun NotificationsCard(
    state: NtfyUiState,
    fieldShape: androidx.compose.foundation.shape.RoundedCornerShape,
    fieldColors: androidx.compose.material3.TextFieldColors,
    onServerUrlChange: (String) -> Unit,
    onTopicChange: (String) -> Unit,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onTokenChange: (String) -> Unit,
    onTest: () -> Unit,
    onSave: () -> Unit,
    onClearPassword: () -> Unit,
    onClearToken: () -> Unit,
) {
    val colors = AppTheme.colors
    val masked = PasswordVisualTransformation()
    SectionCard(title = stringResource(R.string.settings_section_notifications)) {
        Column(
            modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Text(
                text = stringResource(R.string.settings_ntfy_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = state.serverUrl,
                onValueChange = onServerUrlChange,
                label = { Text(stringResource(R.string.settings_ntfy_server_label)) },
                placeholder = { Text(stringResource(R.string.settings_ntfy_server_hint)) },
                singleLine = true,
                isError = state.error == NtfyError.INVALID_SERVER,
                supportingText =
                    if (state.error == NtfyError.INVALID_SERVER) {
                        {
                            Text(
                                text = stringResource(R.string.settings_ntfy_error_server),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    } else {
                        null
                    },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                shape = fieldShape,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.topic,
                onValueChange = onTopicChange,
                label = { Text(stringResource(R.string.settings_ntfy_topic_label)) },
                placeholder = { Text(stringResource(R.string.settings_ntfy_topic_hint)) },
                singleLine = true,
                isError = state.error == NtfyError.INVALID_TOPIC,
                supportingText =
                    if (state.error == NtfyError.INVALID_TOPIC) {
                        {
                            Text(
                                text = stringResource(R.string.settings_ntfy_error_topic),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    } else {
                        null
                    },
                shape = fieldShape,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.username,
                onValueChange = onUsernameChange,
                label = { Text(stringResource(R.string.settings_ntfy_username_label)) },
                singleLine = true,
                shape = fieldShape,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.passwordInput,
                onValueChange = onPasswordChange,
                label = { Text(stringResource(R.string.settings_ntfy_password_label)) },
                supportingText = {
                    Text(
                        stringResource(
                            if (state.hasPassword) {
                                R.string.settings_ntfy_secret_stored
                            } else {
                                R.string.settings_ntfy_secret_optional
                            },
                        ),
                    )
                },
                visualTransformation = masked,
                singleLine = true,
                shape = fieldShape,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )
            if (state.hasPassword) {
                TextButton(onClick = onClearPassword, modifier = Modifier.padding(start = Spacing.xs)) {
                    Text(stringResource(R.string.settings_ntfy_clear_password))
                }
            }
            OutlinedTextField(
                value = state.tokenInput,
                onValueChange = onTokenChange,
                label = { Text(stringResource(R.string.settings_ntfy_token_label)) },
                supportingText = {
                    Text(
                        stringResource(
                            when {
                                state.hasToken -> R.string.settings_ntfy_secret_stored
                                state.tokenFromHost -> R.string.settings_ntfy_token_from_host
                                else -> R.string.settings_ntfy_secret_optional
                            },
                        ),
                    )
                },
                visualTransformation = masked,
                singleLine = true,
                shape = fieldShape,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )
            if (state.hasToken) {
                TextButton(onClick = onClearToken, modifier = Modifier.padding(start = Spacing.xs)) {
                    Text(stringResource(R.string.settings_ntfy_clear_token))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onTest,
                    enabled = !state.testing,
                    modifier = Modifier.weight(1f).testTag("ntfy_test"),
                ) {
                    Text(
                        stringResource(
                            if (state.testing) R.string.settings_test_connecting else R.string.settings_ntfy_test,
                        ),
                    )
                }
                Button(
                    onClick = onSave,
                    enabled = !state.saving,
                    modifier = Modifier.weight(1f).testTag("ntfy_save"),
                ) {
                    Text(
                        stringResource(
                            if (state.saving) R.string.settings_saving else R.string.settings_save,
                        ),
                    )
                }
            }
            state.testResult?.let { result ->
                val message =
                    when (result) {
                        NtfyTestResult.SENT -> stringResource(R.string.settings_ntfy_result_sent)
                        NtfyTestResult.UNAUTHORIZED -> stringResource(R.string.settings_ntfy_result_unauthorized)
                        NtfyTestResult.UNREACHABLE -> stringResource(R.string.settings_ntfy_result_unreachable)
                        NtfyTestResult.SETUP -> stringResource(R.string.settings_ntfy_result_setup)
                    }
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color =
                        if (result == NtfyTestResult.SENT) {
                            colors.statusOkForeground
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                )
            }
            if (state.saved) {
                Text(
                    text = stringResource(R.string.settings_ntfy_saved),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.statusOkForeground,
                )
            }
            if (state.error == NtfyError.ENCRYPTION_FAILED || state.error == NtfyError.SAVE_FAILED) {
                Text(
                    text =
                        stringResource(
                            if (state.error == NtfyError.SAVE_FAILED) {
                                R.string.settings_error_save
                            } else {
                                R.string.settings_error_encryption
                            },
                        ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun VoiceCard(
    state: SettingsUiState,
    onSpeechRateChange: (Float) -> Unit,
    onSpeakPolicyChange: (SpeakPolicy) -> Unit,
    onTtsEngineChange: (String?) -> Unit,
    onOpenSystemTts: () -> Unit,
) {
    val colors = AppTheme.colors
    val tts = state.ttsStatus
    SectionCard(title = stringResource(R.string.settings_section_voice)) {
        Column(
            modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Text(
                text = stringResource(R.string.settings_tts_label).uppercase(),
                style = MonoLabel,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val (value, ok) =
                when {
                    tts == null -> stringResource(R.string.settings_tts_checking) to true
                    !tts.available -> stringResource(R.string.settings_tts_unavailable) to false
                    tts.engine.isNullOrBlank() -> stringResource(R.string.settings_tts_available_no_name) to true
                    else -> stringResource(R.string.settings_tts_available, tts.engine) to true
                }
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = if (ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            )
            if (tts != null && tts.available) {
                Text(
                    text =
                        stringResource(
                            if (tts.englishVoice) {
                                R.string.settings_tts_english_ok
                            } else {
                                R.string.settings_tts_english_missing
                            },
                        ),
                    style = MaterialTheme.typography.bodySmall,
                    color =
                        if (tts.englishVoice) {
                            colors.statusOkForeground
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                )
            }
            if (state.ttsEngines.isNotEmpty() || state.ttsEngine != null) {
                Text(
                    text = stringResource(R.string.settings_tts_engine_label).uppercase(),
                    style = MonoLabel,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = Spacing.xs),
                )
                val systemDefaultLabel = state.ttsEngines.firstOrNull { it.isSystemDefault }?.label
                TtsEngineRow(
                    selected = state.ttsEngine == null,
                    label =
                        if (systemDefaultLabel != null) {
                            stringResource(R.string.settings_tts_engine_default_named, systemDefaultLabel)
                        } else {
                            stringResource(R.string.settings_tts_engine_default)
                        },
                    onClick = { onTtsEngineChange(null) },
                )
                state.ttsEngines.forEach { option ->
                    TtsEngineRow(
                        selected = state.ttsEngine == option.packageName,
                        label = option.label,
                        onClick = { onTtsEngineChange(option.packageName) },
                    )
                }
            }
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.settings_speech_rate_label).uppercase(),
                        style = MonoLabel,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text =
                            stringResource(
                                R.string.settings_speech_rate_value,
                                String.format(Locale.US, "%.2f", state.speechRate),
                            ),
                        style = MonoLabel,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                val rateDescription = stringResource(R.string.settings_speech_rate_label)
                val rateState =
                    stringResource(
                        R.string.settings_speech_rate_value,
                        String.format(Locale.US, "%.2f", state.speechRate),
                    )
                Slider(
                    value = state.speechRate,
                    onValueChange = onSpeechRateChange,
                    valueRange = SettingsRepository.SPEECH_RATE_MIN..SettingsRepository.SPEECH_RATE_MAX,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .semantics {
                                contentDescription = rateDescription
                                stateDescription = rateState
                            },
                )
            }
            Text(
                text = stringResource(R.string.settings_speak_policy_label).uppercase(),
                style = MonoLabel,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SpeakPolicy.entries.forEach { policy ->
                val selected = state.speakPolicy == policy
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = { onSpeakPolicyChange(policy) },
                            ).padding(vertical = Spacing.xxs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selected, onClick = null)
                    Text(
                        text = stringResource(policy.labelRes()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = Spacing.sm),
                    )
                }
            }
            OutlinedButton(
                onClick = onOpenSystemTts,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.settings_tts_system_settings))
            }
        }
    }
}

@Composable
private fun TtsEngineRow(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .padding(vertical = Spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = Spacing.sm),
        )
    }
}

@Composable
private fun AppearanceCard(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
) {
    SectionCard(title = stringResource(R.string.settings_section_appearance)) {
        Row(
            modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ThemeMode.entries.forEach { mode ->
                FilterChip(
                    selected = themeMode == mode,
                    onClick = { onThemeModeChange(mode) },
                    label = { Text(stringResource(mode.labelRes())) },
                )
            }
        }
    }
}

@Composable
private fun AboutCard(
    versionLabel: String,
    onOpenDiagnostics: () -> Unit,
) {
    SectionCard(title = stringResource(R.string.settings_section_about)) {
        Column(modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.diagnostics_version).uppercase(),
                    style = MonoLabel,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = versionLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = stringResource(R.string.settings_about_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.sm),
            )
            TextButton(
                onClick = onOpenDiagnostics,
                modifier = Modifier.padding(top = Spacing.xs),
            ) {
                Text(stringResource(R.string.settings_diagnostics_link))
            }
        }
    }
}

private fun ThemeMode.labelRes(): Int =
    when (this) {
        ThemeMode.SYSTEM -> R.string.settings_theme_system
        ThemeMode.LIGHT -> R.string.settings_theme_light
        ThemeMode.DARK -> R.string.settings_theme_dark
    }

private fun SpeakPolicy.labelRes(): Int =
    when (this) {
        SpeakPolicy.ALWAYS -> R.string.settings_speak_policy_always
        SpeakPolicy.NOT_SILENT -> R.string.settings_speak_policy_not_silent
        SpeakPolicy.NEVER -> R.string.settings_speak_policy_never
    }

private fun ConnectionTestResult.messageRes(): Int =
    when (this) {
        ConnectionTestResult.OK -> R.string.settings_test_ok
        ConnectionTestResult.UNAUTHORIZED -> R.string.settings_test_unauthorized
        ConnectionTestResult.UNREACHABLE -> R.string.settings_test_unreachable
        ConnectionTestResult.SETUP -> R.string.settings_test_setup
    }

private fun SettingsError.messageRes(): Int =
    when (this) {
        SettingsError.EMPTY_URL -> R.string.settings_error_empty_url
        SettingsError.MALFORMED_URL -> R.string.settings_error_malformed_url
        SettingsError.CLEARTEXT_URL -> R.string.settings_error_cleartext_url
        SettingsError.ENCRYPTION_FAILED -> R.string.settings_error_encryption
        SettingsError.SAVE_FAILED -> R.string.settings_error_save
    }
