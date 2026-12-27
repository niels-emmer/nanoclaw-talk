package com.macjuu.nanoclawtalk.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class SettingsError { EMPTY_URL, MALFORMED_URL, CLEARTEXT_URL, ENCRYPTION_FAILED }

data class SettingsUiState(
    val serverUrl: String = "",
    val tokenInput: String = "",
    val hasToken: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val error: SettingsError? = null,
)

@HiltViewModel
class SettingsViewModel
    @Inject
    constructor(
        private val repository: SettingsRepository,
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
            _state.value = _state.value.copy(serverUrl = value, saved = false, error = null)
        }

        fun onTokenChange(value: String) {
            _state.value = _state.value.copy(tokenInput = value, saved = false, error = null)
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
                        )
                } catch (_: IllegalStateException) {
                    _state.value = _state.value.copy(saving = false, error = SettingsError.ENCRYPTION_FAILED)
                }
            }
        }

        private fun ServerUrlValidator.Reason.toSettingsError(): SettingsError =
            when (this) {
                ServerUrlValidator.Reason.EMPTY -> SettingsError.EMPTY_URL
                ServerUrlValidator.Reason.MALFORMED -> SettingsError.MALFORMED_URL
                ServerUrlValidator.Reason.CLEARTEXT -> SettingsError.CLEARTEXT_URL
            }
    }
