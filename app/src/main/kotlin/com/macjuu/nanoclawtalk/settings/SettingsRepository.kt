package com.macjuu.nanoclawtalk.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** How the app reaches the host: through the tailnet, or through the public HTTPS endpoint. */
enum class ConnectionMode { TAILSCALE, PUBLIC }

/** What the settings screen may know about the host configuration. Never the token itself. */
data class HostSettings(
    val serverBaseUrl: String = "",
    val hasToken: Boolean = false,
    val publicBaseUrl: String = "",
    val connectionMode: ConnectionMode = ConnectionMode.TAILSCALE,
) {
    /**
     * The base URL requests use: the tailnet URL, or the public HTTPS URL when that method is
     * selected. Blank until that method's URL has been saved, which reads as "set up".
     *
     * Both URLs are expected to reach the same host: the event cursor (`sync_state`) and
     * pending idempotency keys are shared across them, so switching methods must not lose or
     * duplicate turns.
     */
    val activeBaseUrl: String
        get() = if (connectionMode == ConnectionMode.PUBLIC) publicBaseUrl else serverBaseUrl
}

/** Appearance preference: follow the system, or force light / dark. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** When replies are spoken aloud; silent/vibrate/DND is always silent unless [ALWAYS]. */
enum class SpeakPolicy { ALWAYS, NOT_SILENT, NEVER }

/** Notification (ntfy) settings the app holds for the test publish. Secrets stay sealed. */
data class NtfySettings(
    val serverUrl: String = "",
    val topic: String = "",
    val username: String = "",
    val hasPassword: Boolean = false,
    val hasToken: Boolean = false,
)

/** Decrypted ntfy credentials, only for the test publish. Never stored or logged in plaintext. */
data class NtfyCredentials(
    val serverUrl: String,
    val topic: String,
    val username: String?,
    val password: String?,
    val token: String?,
)

/**
 * The single owner of the host URL and the sealed access token, plus the
 * appearance/voice preferences and the notification (ntfy) settings.
 *
 * Secrets (host token, ntfy password, ntfy access token) are written only in encrypted form;
 * nothing in the UI or view model ever reads them back except [token], [ntfyCredentials] and
 * the suspend reads used for request use.
 */
@Singleton
class SettingsRepository
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
        private val cipher: CredentialCipher,
    ) {
        /**
         * A read failure (corrupt or unreadable store) degrades to empty settings rather than
         * crashing the app — the answer is "not configured", which the user can fix.
         */
        private val safeData: Flow<Preferences> =
            dataStore.data
                .catch { error ->
                    if (error is IOException) emit(emptyPreferences()) else throw error
                }

        val settings: Flow<HostSettings> =
            safeData.map { preferences ->
                HostSettings(
                    serverBaseUrl = preferences[SERVER_BASE_URL].orEmpty(),
                    hasToken = preferences[TOKEN_CIPHERTEXT] != null,
                    publicBaseUrl = preferences[PUBLIC_BASE_URL].orEmpty(),
                    connectionMode =
                        ConnectionMode.entries.firstOrNull { it.name == preferences[CONNECTION_MODE] }
                            ?: ConnectionMode.TAILSCALE,
                )
            }

        val themeMode: Flow<ThemeMode> =
            safeData.map { preferences ->
                ThemeMode.entries.firstOrNull { it.name == preferences[THEME_MODE] } ?: ThemeMode.SYSTEM
            }

        val speechRate: Flow<Float> = safeData.map { preferences -> preferences[SPEECH_RATE] ?: DEFAULT_SPEECH_RATE }

        val speakPolicy: Flow<SpeakPolicy> =
            safeData.map { preferences ->
                SpeakPolicy.entries.firstOrNull { it.name == preferences[SPEAK_POLICY] } ?: SpeakPolicy.NOT_SILENT
            }

        /** Stored TTS engine package, or null to follow the system default. */
        val ttsEngine: Flow<String?> =
            safeData.map { preferences ->
                preferences[TTS_ENGINE]?.takeIf { it.isNotBlank() }
            }

        /**
         * The session the app shows (D33), or null to follow the host's active session. A
         * closed session can be selected to read its history; sending always goes to the
         * active one.
         */
        val selectedSessionId: Flow<String?> =
            safeData.map { preferences -> preferences[SELECTED_SESSION]?.takeIf { it.isNotBlank() } }

        val ntfySettings: Flow<NtfySettings> =
            safeData.map { preferences ->
                NtfySettings(
                    serverUrl = preferences[NTFY_SERVER_URL].orEmpty(),
                    topic = preferences[NTFY_TOPIC].orEmpty(),
                    username = preferences[NTFY_USERNAME].orEmpty(),
                    hasPassword = preferences[NTFY_PASSWORD_CIPHERTEXT] != null,
                    hasToken = preferences[NTFY_TOKEN_CIPHERTEXT] != null,
                )
            }

        /**
         * Saves both base URLs, the selected connection method and, when a non-blank token is
         * given, seals it into place. A blank token means "leave the stored token alone" — the
         * screen never holds it. A blank URL clears its slot (the method that needs it then
         * reads as "set up" until a URL is saved).
         *
         * @throws IllegalStateException when the token could not be encrypted.
         */
        suspend fun save(
            serverBaseUrl: String,
            token: String?,
            publicBaseUrl: String,
            connectionMode: ConnectionMode,
        ) {
            val sealed =
                token?.takeIf { it.isNotBlank() }?.let {
                    cipher.encrypt(it) ?: error("token encryption failed")
                }
            dataStore.edit { preferences ->
                preferences[SERVER_BASE_URL] = serverBaseUrl
                preferences[PUBLIC_BASE_URL] = publicBaseUrl
                preferences[CONNECTION_MODE] = connectionMode.name
                if (sealed != null) preferences[TOKEN_CIPHERTEXT] = sealed
            }
        }

        /** The decrypted token for request use, or null when unset or unreadable. */
        suspend fun token(): String? = safeData.first()[TOKEN_CIPHERTEXT]?.let(cipher::decrypt)

        suspend fun setThemeMode(mode: ThemeMode) {
            dataStore.edit { preferences -> preferences[THEME_MODE] = mode.name }
        }

        /** Select the session the app shows; null returns to following the active session. */
        suspend fun setSelectedSession(sessionId: String?) {
            dataStore.edit { preferences ->
                if (sessionId.isNullOrBlank()) {
                    preferences.remove(SELECTED_SESSION)
                } else {
                    preferences[SELECTED_SESSION] = sessionId
                }
            }
        }

        suspend fun speechRateOnce(): Float = safeData.first()[SPEECH_RATE] ?: DEFAULT_SPEECH_RATE

        suspend fun setSpeechRate(rate: Float) {
            dataStore.edit { preferences ->
                preferences[SPEECH_RATE] = rate.coerceIn(SPEECH_RATE_MIN, SPEECH_RATE_MAX)
            }
        }

        suspend fun speakPolicyOnce(): SpeakPolicy =
            safeData.first()[SPEAK_POLICY]?.let { name -> SpeakPolicy.entries.firstOrNull { it.name == name } }
                ?: SpeakPolicy.NOT_SILENT

        suspend fun setSpeakPolicy(policy: SpeakPolicy) {
            dataStore.edit { preferences -> preferences[SPEAK_POLICY] = policy.name }
        }

        suspend fun ttsEngineOnce(): String? = safeData.first()[TTS_ENGINE]?.takeIf { it.isNotBlank() }

        suspend fun setTtsEngine(packageName: String?) {
            dataStore.edit { preferences ->
                if (packageName.isNullOrBlank()) {
                    preferences.remove(TTS_ENGINE)
                } else {
                    preferences[TTS_ENGINE] = packageName
                }
            }
        }

        /**
         * Saves the ntfy server/topic/username and, when non-blank, the sealed password and
         * access token. Blank secrets leave the stored ones alone.
         *
         * @throws IllegalStateException when a secret could not be encrypted.
         */
        suspend fun saveNtfy(
            serverUrl: String,
            topic: String,
            username: String,
            password: String?,
            token: String?,
        ) {
            val sealedPassword =
                password?.takeIf { it.isNotBlank() }?.let {
                    cipher.encrypt(it) ?: error("password encryption failed")
                }
            val sealedToken =
                token?.takeIf { it.isNotBlank() }?.let {
                    cipher.encrypt(it) ?: error("token encryption failed")
                }
            dataStore.edit { preferences ->
                preferences[NTFY_SERVER_URL] = serverUrl
                preferences[NTFY_TOPIC] = topic
                preferences[NTFY_USERNAME] = username
                if (sealedPassword != null) preferences[NTFY_PASSWORD_CIPHERTEXT] = sealedPassword
                if (sealedToken != null) preferences[NTFY_TOKEN_CIPHERTEXT] = sealedToken
            }
        }

        suspend fun clearNtfyPassword() {
            dataStore.edit { preferences -> preferences.remove(NTFY_PASSWORD_CIPHERTEXT) }
        }

        suspend fun clearNtfyToken() {
            dataStore.edit { preferences -> preferences.remove(NTFY_TOKEN_CIPHERTEXT) }
        }

        /** Decrypted ntfy settings for the test publish, or null when unset or unreadable. */
        suspend fun ntfyCredentials(): NtfyCredentials? {
            val preferences = safeData.first()
            val serverUrl = preferences[NTFY_SERVER_URL].orEmpty()
            val topic = preferences[NTFY_TOPIC].orEmpty()
            if (serverUrl.isBlank() || topic.isBlank()) return null
            return NtfyCredentials(
                serverUrl = serverUrl,
                topic = topic,
                username = preferences[NTFY_USERNAME]?.takeIf { it.isNotBlank() },
                password = preferences[NTFY_PASSWORD_CIPHERTEXT]?.let(cipher::decrypt),
                token = preferences[NTFY_TOKEN_CIPHERTEXT]?.let(cipher::decrypt),
            )
        }

        companion object {
            const val DEFAULT_SPEECH_RATE = 1.0f
            const val SPEECH_RATE_MIN = 0.7f
            const val SPEECH_RATE_MAX = 1.5f

            private val SERVER_BASE_URL = stringPreferencesKey("server_base_url")
            private val PUBLIC_BASE_URL = stringPreferencesKey("public_base_url")
            private val CONNECTION_MODE = stringPreferencesKey("connection_mode")
            private val TOKEN_CIPHERTEXT = stringPreferencesKey("auth_token_ciphertext")
            private val THEME_MODE = stringPreferencesKey("theme_mode")
            private val SPEECH_RATE = floatPreferencesKey("speech_rate")
            private val SPEAK_POLICY = stringPreferencesKey("speak_policy")
            private val TTS_ENGINE = stringPreferencesKey("tts_engine")
            private val SELECTED_SESSION = stringPreferencesKey("selected_session")
            private val NTFY_SERVER_URL = stringPreferencesKey("ntfy_server_url")
            private val NTFY_TOPIC = stringPreferencesKey("ntfy_topic")
            private val NTFY_USERNAME = stringPreferencesKey("ntfy_username")
            private val NTFY_PASSWORD_CIPHERTEXT = stringPreferencesKey("ntfy_password_ciphertext")
            private val NTFY_TOKEN_CIPHERTEXT = stringPreferencesKey("ntfy_token_ciphertext")
        }
    }
