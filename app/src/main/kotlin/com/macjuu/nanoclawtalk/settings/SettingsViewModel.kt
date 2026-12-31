package com.macjuu.nanoclawtalk.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.macjuu.nanoclawtalk.data.ApiOutcome
import com.macjuu.nanoclawtalk.data.HostNtfyConfig
import com.macjuu.nanoclawtalk.data.MobileApi
import com.macjuu.nanoclawtalk.voice.TtsEngineOption
import com.macjuu.nanoclawtalk.voice.TtsProbe
import com.macjuu.nanoclawtalk.voice.TtsStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

enum class SettingsError { EMPTY_URL, MALFORMED_URL, CLEARTEXT_URL, ENCRYPTION_FAILED, SAVE_FAILED }

enum class ConnectionTestResult { OK, UNAUTHORIZED, UNREACHABLE, SETUP }

enum class NtfyTestResult { SENT, UNAUTHORIZED, UNREACHABLE, SETUP }

enum class NtfyError { INVALID_SERVER, INVALID_TOPIC, ENCRYPTION_FAILED, SAVE_FAILED }

data class NtfyUiState(
    val serverUrl: String = "",
    val topic: String = "",
    val username: String = "",
    val passwordInput: String = "",
    val tokenInput: String = "",
    val hasPassword: Boolean = false,
    val hasToken: Boolean = false,
    val tokenFromHost: Boolean = false,
    val testing: Boolean = false,
    val testResult: NtfyTestResult? = null,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val error: NtfyError? = null,
)

/**
 * Fill the Notifications card from the host's own ntfy config. A field is filled only when the
 * user has not touched it, the screen field is blank **and** nothing is stored locally —
 * checked against [stored] as well as the screen state, because the host fetch can complete
 * before the stored ntfy values have been seeded on screen (and the later seed never
 * overwrites a non-blank field).
 */
internal fun applyHostNtfyConfig(
    current: NtfyUiState,
    stored: NtfySettings,
    host: HostNtfyConfig,
    touchedServer: Boolean,
    touchedTopic: Boolean,
    touchedUsername: Boolean,
    touchedToken: Boolean,
): NtfyUiState {
    val fillServer = !touchedServer && current.serverUrl.isBlank() && stored.serverUrl.isBlank()
    val fillTopic = !touchedTopic && current.topic.isBlank() && stored.topic.isBlank()
    val fillUser = !touchedUsername && current.username.isBlank() && stored.username.isBlank()
    val fillToken =
        !touchedToken &&
            current.tokenInput.isBlank() &&
            !current.hasToken &&
            !stored.hasToken &&
            !host.token.isNullOrBlank()
    return current.copy(
        serverUrl = if (fillServer) host.server.orEmpty() else current.serverUrl,
        topic = if (fillTopic) host.topic.orEmpty() else current.topic,
        username = if (fillUser) host.username.orEmpty() else current.username,
        tokenInput = if (fillToken) host.token.orEmpty() else current.tokenInput,
        tokenFromHost = fillToken || current.tokenFromHost,
    )
}

data class SettingsUiState(
    val serverUrl: String = "",
    val publicUrl: String = "",
    val connectionMode: ConnectionMode = ConnectionMode.TAILSCALE,
    val tokenInput: String = "",
    val hasToken: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val error: SettingsError? = null,
    val tokenVisible: Boolean = false,
    val testing: Boolean = false,
    val testResult: ConnectionTestResult? = null,
    val ntfy: NtfyUiState = NtfyUiState(),
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val speechRate: Float = SettingsRepository.DEFAULT_SPEECH_RATE,
    val speakPolicy: SpeakPolicy = SpeakPolicy.NOT_SILENT,
    val ttsStatus: TtsStatus? = null,
    val ttsEngines: List<TtsEngineOption> = emptyList(),
    val ttsEngine: String? = null,
)

@HiltViewModel
class SettingsViewModel
    @Inject
    constructor(
        private val repository: SettingsRepository,
        private val api: MobileApi,
        private val ntfyApi: NtfyApi,
        private val ttsProbe: TtsProbe,
    ) : ViewModel() {
        private val _state = MutableStateFlow(SettingsUiState())
        val state: StateFlow<SettingsUiState> = _state.asStateFlow()

        // Fields the user has edited are never re-seeded from storage (so clearing a field to
        // empty is not undone by the next DataStore emission).
        private var serverUrlTouched = false
        private var publicUrlTouched = false
        private var connectionModeTouched = false
        private var ntfyServerTouched = false
        private var ntfyTopicTouched = false
        private var ntfyUsernameTouched = false
        private var ntfyTokenTouched = false
        private var hostNtfyRequested = false

        init {
            viewModelScope.launch {
                repository.settings.collect { stored ->
                    _state.update { current ->
                        current.copy(
                            serverUrl = if (serverUrlTouched) current.serverUrl else stored.serverBaseUrl,
                            publicUrl = if (publicUrlTouched) current.publicUrl else stored.publicBaseUrl,
                            connectionMode =
                                if (connectionModeTouched) current.connectionMode else stored.connectionMode,
                            hasToken = stored.hasToken,
                        )
                    }
                    maybeLoadHostNtfyConfig()
                }
            }
            viewModelScope.launch {
                repository.ntfySettings.collect { stored ->
                    _state.update { current ->
                        val ntfy = current.ntfy
                        current.copy(
                            ntfy =
                                ntfy.copy(
                                    // A touched field keeps what the user typed (even empty); a
                                    // host-prefilled value (non-blank, not stored) is also kept so
                                    // an unrelated DataStore write cannot wipe it back to blank.
                                    serverUrl =
                                        if (ntfyServerTouched || ntfy.serverUrl.isNotBlank()) {
                                            ntfy.serverUrl
                                        } else {
                                            stored.serverUrl
                                        },
                                    topic =
                                        if (ntfyTopicTouched || ntfy.topic.isNotBlank()) {
                                            ntfy.topic
                                        } else {
                                            stored.topic
                                        },
                                    username =
                                        if (ntfyUsernameTouched || ntfy.username.isNotBlank()) {
                                            ntfy.username
                                        } else {
                                            stored.username
                                        },
                                    hasPassword = stored.hasPassword,
                                    hasToken = stored.hasToken,
                                ),
                        )
                    }
                }
            }
            viewModelScope.launch {
                repository.themeMode.collect { mode -> _state.update { it.copy(themeMode = mode) } }
            }
            viewModelScope.launch {
                repository.speechRate.collect { rate -> _state.update { it.copy(speechRate = rate) } }
            }
            viewModelScope.launch {
                repository.speakPolicy.collect { policy -> _state.update { it.copy(speakPolicy = policy) } }
            }
            viewModelScope.launch {
                val engines =
                    try {
                        ttsProbe.installedEngines()
                    } catch (_: RuntimeException) {
                        emptyList()
                    }
                _state.update { it.copy(ttsEngines = engines) }
            }
            viewModelScope.launch {
                repository.ttsEngine.collect { engine ->
                    _state.update { it.copy(ttsEngine = engine, ttsStatus = null) }
                    val status =
                        try {
                            ttsProbe.probe(engine)
                        } catch (_: RuntimeException) {
                            TtsStatus(available = false)
                        }
                    _state.update { it.copy(ttsStatus = status) }
                }
            }
        }

        fun onServerUrlChange(value: String) {
            serverUrlTouched = true
            _state.update { it.copy(serverUrl = value, saved = false, error = null, testResult = null) }
        }

        fun onPublicUrlChange(value: String) {
            publicUrlTouched = true
            _state.update { it.copy(publicUrl = value, saved = false, error = null, testResult = null) }
        }

        fun onConnectionModeChange(mode: ConnectionMode) {
            connectionModeTouched = true
            _state.update { it.copy(connectionMode = mode, saved = false, error = null, testResult = null) }
        }

        /** The URL of the method currently selected in the card. */
        private fun selectedUrl(state: SettingsUiState): String =
            if (state.connectionMode == ConnectionMode.PUBLIC) state.publicUrl else state.serverUrl

        fun onTokenChange(value: String) {
            _state.update { it.copy(tokenInput = value, saved = false, error = null, testResult = null) }
        }

        fun toggleTokenVisibility() {
            _state.update { it.copy(tokenVisible = !it.tokenVisible) }
        }

        fun consumeSaved() {
            _state.update { it.copy(saved = false, tokenVisible = false) }
        }

        /** Leaving the screen hides a token the user had revealed. */
        fun hideToken() {
            _state.update { if (it.tokenVisible) it.copy(tokenVisible = false) else it }
        }

        fun save() {
            val current = _state.value
            if (current.saving) return
            val usePublic = current.connectionMode == ConnectionMode.PUBLIC
            // The selected method's URL is required and validated. The other slot keeps its
            // stored value unless the text left in it is a valid URL (or deliberately blank) —
            // unfinished text in the inactive field must not block saving the selected method
            // or overwrite the stored URL with it.
            val selected =
                when (val result = ServerUrlValidator.validate(selectedUrl(current))) {
                    is ServerUrlValidator.Result.Invalid -> {
                        _state.update { it.copy(error = result.reason.toSettingsError(), saved = false) }
                        return
                    }

                    is ServerUrlValidator.Result.Valid -> {
                        result.url
                    }
                }
            _state.update { it.copy(saving = true, error = null, saved = false) }
            val typedToken = current.tokenInput.isNotBlank()
            viewModelScope.launch {
                try {
                    val stored = repository.settings.first()
                    val other = unusedSlotValue(if (usePublic) current.serverUrl else current.publicUrl)
                    val serverUrl = if (usePublic) other ?: stored.serverBaseUrl else selected
                    val publicUrl = if (usePublic) selected else other ?: stored.publicBaseUrl
                    repository.save(
                        serverBaseUrl = serverUrl,
                        token = current.tokenInput,
                        publicBaseUrl = publicUrl,
                        connectionMode = current.connectionMode,
                    )
                    _state.update {
                        it.copy(
                            serverUrl = serverUrl,
                            publicUrl = publicUrl,
                            tokenInput = "",
                            hasToken = current.hasToken || typedToken,
                            saving = false,
                            saved = true,
                            tokenVisible = false,
                        )
                    }
                    hostNtfyRequested = false
                    maybeLoadHostNtfyConfig()
                } catch (_: IllegalStateException) {
                    _state.update { it.copy(saving = false, error = SettingsError.ENCRYPTION_FAILED) }
                } catch (_: IOException) {
                    _state.update { it.copy(saving = false, error = SettingsError.SAVE_FAILED) }
                }
            }
        }

        /**
         * The value to store for the URL slot the user is not saving: "" when cleared, the
         * normalised URL when valid, or null to leave the stored value untouched.
         */
        private fun unusedSlotValue(raw: String): String? {
            if (raw.isBlank()) return ""
            return when (val result = ServerUrlValidator.validate(raw)) {
                is ServerUrlValidator.Result.Valid -> result.url
                is ServerUrlValidator.Result.Invalid -> null
            }
        }

        /** A stored URL in the validator's normal form, so the token guard compares like with like. */
        private fun canonical(raw: String): String =
            when (val result = ServerUrlValidator.validate(raw)) {
                is ServerUrlValidator.Result.Valid -> result.url
                is ServerUrlValidator.Result.Invalid -> raw
            }

        /**
         * Calls the host's events endpoint with the URL and token on screen (or the stored token
         * when the field is blank) and reports what the host answered. The selected connection
         * method decides which URL is tested.
         */
        fun testConnection() {
            val current = _state.value
            if (current.testing) return
            val url =
                when (val result = ServerUrlValidator.validate(selectedUrl(current))) {
                    is ServerUrlValidator.Result.Invalid -> {
                        _state.update { it.copy(testResult = ConnectionTestResult.SETUP, error = null) }
                        return
                    }

                    is ServerUrlValidator.Result.Valid -> {
                        result.url
                    }
                }
            _state.update { it.copy(testing = true, testResult = null) }
            viewModelScope.launch {
                val stored = repository.settings.first()
                // The stored token may only be sent to the host it was saved for; a different
                // URL on screen must bring its own token. Either saved URL of the same host
                // (tailnet or public) is allowed.
                val token =
                    current.tokenInput.takeIf { it.isNotBlank() }
                        ?: if (url == canonical(stored.serverBaseUrl) || url == canonical(stored.publicBaseUrl)) {
                            repository.token()
                        } else {
                            null
                        }
                if (token.isNullOrBlank()) {
                    _state.update { it.copy(testing = false, testResult = ConnectionTestResult.SETUP) }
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
                _state.update { it.copy(testing = false, testResult = result) }
            }
        }

        // --- Appearance -------------------------------------------------------------------

        fun setThemeMode(mode: ThemeMode) {
            _state.update { it.copy(themeMode = mode) }
            viewModelScope.launch { repository.setThemeMode(mode) }
        }

        // --- Voice ------------------------------------------------------------------------

        fun setSpeechRate(rate: Float) {
            val clamped = rate.coerceIn(SettingsRepository.SPEECH_RATE_MIN, SettingsRepository.SPEECH_RATE_MAX)
            _state.update { it.copy(speechRate = clamped) }
            viewModelScope.launch { repository.setSpeechRate(clamped) }
        }

        fun setSpeakPolicy(policy: SpeakPolicy) {
            _state.update { it.copy(speakPolicy = policy) }
            viewModelScope.launch { repository.setSpeakPolicy(policy) }
        }

        /** Pick a TTS engine, or null to follow the system default. */
        fun setTtsEngine(packageName: String?) {
            _state.update { it.copy(ttsEngine = packageName) }
            viewModelScope.launch { repository.setTtsEngine(packageName) }
        }

        // --- Notifications (ntfy) ---------------------------------------------------------

        fun onNtfyServerUrlChange(value: String) {
            ntfyServerTouched = true
            updateNtfy { it.copy(serverUrl = value, saved = false, testResult = null, error = null) }
        }

        fun onNtfyTopicChange(value: String) {
            ntfyTopicTouched = true
            updateNtfy { it.copy(topic = value, saved = false, testResult = null, error = null) }
        }

        fun onNtfyUsernameChange(value: String) {
            ntfyUsernameTouched = true
            updateNtfy { it.copy(username = value, saved = false, testResult = null, error = null) }
        }

        fun onNtfyPasswordChange(value: String) {
            updateNtfy { it.copy(passwordInput = value, saved = false, testResult = null, error = null) }
        }

        fun onNtfyTokenChange(value: String) {
            ntfyTokenTouched = true
            updateNtfy {
                it.copy(
                    tokenInput = value,
                    tokenFromHost = false,
                    saved = false,
                    testResult = null,
                    error = null,
                )
            }
        }

        fun clearNtfyPassword() {
            viewModelScope.launch {
                repository.clearNtfyPassword()
                updateNtfy { it.copy(hasPassword = false, saved = false, testResult = null) }
            }
        }

        fun clearNtfyToken() {
            ntfyTokenTouched = true
            viewModelScope.launch {
                repository.clearNtfyToken()
                updateNtfy { it.copy(hasToken = false, tokenFromHost = false, saved = false, testResult = null) }
            }
        }

        fun testNotification() {
            val current = _state.value.ntfy
            if (current.testing) return
            val valid =
                when (val validation = validateNtfy(current.serverUrl, current.topic)) {
                    is NtfyValidation.Invalid -> {
                        updateNtfy { it.copy(testResult = NtfyTestResult.SETUP, error = validation.error) }
                        return
                    }

                    is NtfyValidation.Valid -> {
                        validation
                    }
                }
            updateNtfy { it.copy(testing = true, testResult = null, error = null) }
            viewModelScope.launch {
                // Stored secrets belong to the stored server: only reuse them when the URL on
                // screen is that same server, so a different typed host never receives them.
                val stored = repository.ntfyCredentials()?.takeIf { it.serverUrl == valid.serverUrl }
                val credentials =
                    NtfyCredentials(
                        serverUrl = valid.serverUrl,
                        topic = valid.topic,
                        username = current.username.trim().takeIf { it.isNotBlank() } ?: stored?.username,
                        password = current.passwordInput.takeIf { it.isNotBlank() } ?: stored?.password,
                        token = current.tokenInput.takeIf { it.isNotBlank() } ?: stored?.token,
                    )
                val result =
                    when (val outcome = ntfyApi.publish(credentials, TEST_MESSAGE)) {
                        NtfyOutcome.Sent -> NtfyTestResult.SENT
                        NtfyOutcome.Unauthorized -> NtfyTestResult.UNAUTHORIZED
                        is NtfyOutcome.HttpError, is NtfyOutcome.Unreachable -> NtfyTestResult.UNREACHABLE
                    }
                updateNtfy { it.copy(testing = false, testResult = result) }
            }
        }

        fun saveNotifications() {
            val current = _state.value.ntfy
            if (current.saving) return
            val valid =
                when (val validation = validateNtfy(current.serverUrl, current.topic)) {
                    is NtfyValidation.Invalid -> {
                        updateNtfy { it.copy(error = validation.error, saved = false) }
                        return
                    }

                    is NtfyValidation.Valid -> {
                        validation
                    }
                }
            updateNtfy { it.copy(saving = true, error = null, saved = false) }
            val typedPassword = current.passwordInput.isNotBlank()
            val typedToken = current.tokenInput.isNotBlank()
            viewModelScope.launch {
                try {
                    repository.saveNtfy(
                        serverUrl = valid.serverUrl,
                        topic = valid.topic,
                        username = current.username.trim(),
                        password = current.passwordInput,
                        token = current.tokenInput,
                    )
                    updateNtfy {
                        it.copy(
                            serverUrl = valid.serverUrl,
                            topic = valid.topic,
                            username = it.username.trim(),
                            passwordInput = "",
                            tokenInput = "",
                            tokenFromHost = false,
                            saving = false,
                            saved = true,
                            hasPassword = it.hasPassword || typedPassword,
                            hasToken = it.hasToken || typedToken,
                        )
                    }
                } catch (_: IllegalStateException) {
                    updateNtfy { it.copy(saving = false, error = NtfyError.ENCRYPTION_FAILED) }
                } catch (_: IOException) {
                    updateNtfy { it.copy(saving = false, error = NtfyError.SAVE_FAILED) }
                }
            }
        }

        /**
         * The host knows its own ntfy configuration (server, topic, publish token), so the
         * Notifications card starts populated instead of asking the user to retype what is
         * already working. Only fills fields the user has not touched or stored; the token is
         * kept masked in the input and only persisted when the user presses Save.
         */
        private fun maybeLoadHostNtfyConfig() {
            if (hostNtfyRequested) return
            hostNtfyRequested = true
            viewModelScope.launch {
                val stored = repository.settings.first()
                val token = repository.token()
                val baseUrl = stored.activeBaseUrl
                if (baseUrl.isBlank() || token.isNullOrBlank()) {
                    hostNtfyRequested = false
                    return@launch
                }
                when (val outcome = api.notificationsConfig(baseUrl, token)) {
                    is ApiOutcome.Success -> {
                        val config = outcome.value.ntfy ?: return@launch
                        // Stored local values win even before the ntfy collector has seeded the
                        // screen: the host fetch can finish first, and a fill based on the
                        // still-blank screen state would clobber the user's saved settings.
                        val storedNtfy = repository.ntfySettings.first()
                        updateNtfy { current ->
                            applyHostNtfyConfig(
                                current = current,
                                stored = storedNtfy,
                                host = config,
                                touchedServer = ntfyServerTouched,
                                touchedTopic = ntfyTopicTouched,
                                touchedUsername = ntfyUsernameTouched,
                                touchedToken = ntfyTokenTouched,
                            )
                        }
                    }

                    else -> {
                        hostNtfyRequested = false
                    }
                }
            }
        }

        private fun updateNtfy(transform: (NtfyUiState) -> NtfyUiState) {
            _state.update { it.copy(ntfy = transform(it.ntfy)) }
        }

        private sealed interface NtfyValidation {
            data class Valid(
                val serverUrl: String,
                val topic: String,
            ) : NtfyValidation

            data class Invalid(
                val error: NtfyError,
            ) : NtfyValidation
        }

        private fun validateNtfy(
            serverUrl: String,
            topic: String,
        ): NtfyValidation {
            val server =
                when (val result = ServerUrlValidator.validate(serverUrl)) {
                    is ServerUrlValidator.Result.Invalid -> return NtfyValidation.Invalid(NtfyError.INVALID_SERVER)
                    is ServerUrlValidator.Result.Valid -> result.url
                }
            val trimmed = topic.trim()
            if (!TOPIC_REGEX.matches(trimmed)) return NtfyValidation.Invalid(NtfyError.INVALID_TOPIC)
            return NtfyValidation.Valid(server, trimmed)
        }

        private fun ServerUrlValidator.Reason.toSettingsError(): SettingsError =
            when (this) {
                ServerUrlValidator.Reason.EMPTY -> SettingsError.EMPTY_URL
                ServerUrlValidator.Reason.MALFORMED -> SettingsError.MALFORMED_URL
                ServerUrlValidator.Reason.CLEARTEXT -> SettingsError.CLEARTEXT_URL
            }

        private companion object {
            val TOPIC_REGEX = Regex("^[A-Za-z0-9_-]{1,64}$")
            const val TEST_MESSAGE = "NanoClaw Talk — test notification"
        }
    }
