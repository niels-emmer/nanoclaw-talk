package com.macjuu.nanoclawtalk.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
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

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onSaved: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.saved) {
        if (state.saved) {
            viewModel.consumeSaved()
            onSaved()
        }
    }
    SettingsScreenContent(
        state = state,
        onBack = {
            viewModel.hideToken()
            onBack()
        },
        onServerUrlChange = viewModel::onServerUrlChange,
        onTokenChange = viewModel::onTokenChange,
        onToggleTokenVisibility = viewModel::toggleTokenVisibility,
        onSave = viewModel::save,
        onTestConnection = viewModel::testConnection,
        onOpenDiagnostics = onOpenDiagnostics,
    )
}

@Composable
internal fun SettingsScreenContent(
    state: SettingsUiState,
    onBack: () -> Unit,
    onServerUrlChange: (String) -> Unit,
    onTokenChange: (String) -> Unit,
    onToggleTokenVisibility: () -> Unit,
    onSave: () -> Unit,
    onTestConnection: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    versionLabel: String = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
) {
    val colors = AppTheme.colors
    val fieldShape = FieldShape
    val fieldColors =
        androidx.compose.material3.OutlinedTextFieldDefaults.colors(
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
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            SectionCard(title = stringResource(R.string.settings_section_connection)) {
                Column(
                    modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    OutlinedTextField(
                        value = state.serverUrl,
                        onValueChange = onServerUrlChange,
                        label = { Text(stringResource(R.string.settings_server_url_label)) },
                        placeholder = { Text(stringResource(R.string.settings_server_url_hint)) },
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
                            modifier = Modifier.weight(1f),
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
                            modifier = Modifier.weight(1f),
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
            SectionCard(title = stringResource(R.string.settings_section_voice)) {
                Text(
                    text = stringResource(R.string.settings_voice_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier =
                        Modifier.padding(
                            start = Spacing.lg,
                            end = Spacing.lg,
                            top = Spacing.xs,
                            bottom = Spacing.lg,
                        ),
                )
            }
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
    }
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
    }
