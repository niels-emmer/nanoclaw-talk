package com.macjuu.nanoclawtalk.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.macjuu.nanoclawtalk.data.ApiOutcome
import com.macjuu.nanoclawtalk.data.MobileApi
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class SettingsError { EMPTY_URL, MALFORMED_URL, CLEARTEXT_URL, ENCRYPTION_FAILED }

enum class ConnectionTestResult { OK, UNAUTHORIZED, UNREACHABLE, SETUP }

data class SettingsUiState(
    val serverUrl: String = "",
    val tokenInput: String = "",
    val hasToken: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val error: SettingsError? = null,
    val tokenVisible: Boolean = false,
    val testing: Boolean = false,
    val testResult: ConnectionTestResult? = null,
)

@HiltViewModel
class SettingsViewModel
    @Inject
    constructor(
        private val repository: SettingsRepository,
        private val api: MobileApi,
    ) : ViewModel() {
        private val _state = MutableStateFlow(SettingsUiState())
        val state: StateFlow<SettingsUiState> = _state.asStateFlow()

        init {
            viewModelScope.launch {
                val stored = repository.settings.first()
                val current = _state.value
                // Only seed the field if the user has not already started typing into it.
                _state.value =
                    current.copy(
                        serverUrl = if (current.serverUrl.isEmpty()) stored.serverBaseUrl else current.serverUrl,
                        hasToken = stored.hasToken,
                    )
            }
        }

        fun onServerUrlChange(value: String) {
            _state.value = _state.value.copy(serverUrl = value, saved = false, error = null, testResult = null)
        }

        fun onTokenChange(value: String) {
            _state.value = _state.value.copy(tokenInput = value, saved = false, error = null, testResult = null)
        }

        fun toggleTokenVisibility() {
            _state.value = _state.value.copy(tokenVisible = !_state.value.tokenVisible)
        }

        fun consumeSaved() {
            _state.value = _state.value.copy(saved = false, tokenVisible = false)
        }

        /** Leaving the screen hides a token the user had revealed. */
        fun hideToken() {
            if (_state.value.tokenVisible) {
                _state.value = _state.value.copy(tokenVisible = false)
            }
        }

        fun save() {
            val current = _state.value
            if (current.saving) return
            val url =
                when (val result = ServerUrlValidator.validate(current.serverUrl)) {
                    is ServerUrlValidator.Result.Invalid -> {
                        _state.value = current.copy(error = result.reason.toSettingsError(), saved = false)
                        return
                    }

                    is ServerUrlValidator.Result.Valid -> {
                        result.url
                    }
                }
            viewModelScope.launch {
                _state.value = _state.value.copy(saving = true, error = null, saved = false)
                try {
                    repository.save(url, token = current.tokenInput)
                    _state.value =
                        _state.value.copy(
                            serverUrl = url,
                            tokenInput = "",
                            hasToken = current.hasToken || current.tokenInput.isNotBlank(),
                            saving = false,
                            saved = true,
                            tokenVisible = false,
                        )
                } catch (_: IllegalStateException) {
                    _state.value = _state.value.copy(saving = false, error = SettingsError.ENCRYPTION_FAILED)
                }
            }
        }

        /**
         * Calls the host's events endpoint with the URL and token on screen (or the stored token
         * when the field is blank) and reports what the host answered.
         */
        fun testConnection() {
            val current = _state.value
            if (current.testing) return
            val url =
                when (val result = ServerUrlValidator.validate(current.serverUrl)) {
                    is ServerUrlValidator.Result.Invalid -> {
                        _state.value = current.copy(testResult = ConnectionTestResult.SETUP, error = null)
                        return
                    }

                    is ServerUrlValidator.Result.Valid -> {
                        result.url
                    }
                }
            viewModelScope.launch {
                _state.value = _state.value.copy(testing = true, testResult = null)
                val stored = repository.settings.first()
                // The stored token may only be sent to the host it was saved for; a different
                // URL on screen must bring its own token.
                val token =
                    current.tokenInput.takeIf { it.isNotBlank() }
                        ?: if (url == stored.serverBaseUrl) repository.token() else null
                if (token.isNullOrBlank()) {
                    _state.value = _state.value.copy(testing = false, testResult = ConnectionTestResult.SETUP)
                    return@launch
                }
                val outcome = api.events(url, token, after = 0, limit = 1)
                val result =
                    when (outcome) {
                        is ApiOutcome.Success -> {
                            ConnectionTestResult.OK
                        }

                        ApiOutcome.Unauthorized -> {
                            ConnectionTestResult.UNAUTHORIZED
                        }

                        is ApiOutcome.HttpError, is ApiOutcome.Unreachable, is ApiOutcome.Malformed -> {
                            ConnectionTestResult.UNREACHABLE
                        }
                    }
                _state.value = _state.value.copy(testing = false, testResult = result)
            }
        }

        private fun ServerUrlValidator.Reason.toSettingsError(): SettingsError =
            when (this) {
                ServerUrlValidator.Reason.EMPTY -> SettingsError.EMPTY_URL
                ServerUrlValidator.Reason.MALFORMED -> SettingsError.MALFORMED_URL
                ServerUrlValidator.Reason.CLEARTEXT -> SettingsError.CLEARTEXT_URL
            }
    }
