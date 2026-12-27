package com.macjuu.nanoclawtalk.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** What the settings screen may know about the host configuration. Never the token itself. */
data class HostSettings(
    val serverBaseUrl: String = "",
    val hasToken: Boolean = false,
)

/**
 * The single owner of the host URL and the sealed access token.
 *
 * The token is written only in encrypted form; nothing in the UI or view model
 * ever reads it back except [token], which is for request use.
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
                )
            }

        /**
         * Saves the base URL and, when a non-blank token is given, seals it into place.
         * A blank token means "leave the stored token alone" — the screen never holds it.
         *
         * @throws IllegalStateException when the token could not be encrypted.
         */
        suspend fun save(
            serverBaseUrl: String,
            token: String?,
        ) {
            val sealed =
                token?.takeIf { it.isNotBlank() }?.let {
                    cipher.encrypt(it) ?: error("token encryption failed")
                }
            dataStore.edit { preferences ->
                preferences[SERVER_BASE_URL] = serverBaseUrl
                if (sealed != null) preferences[TOKEN_CIPHERTEXT] = sealed
            }
        }

        /** The decrypted token for request use, or null when unset or unreadable. */
        suspend fun token(): String? = safeData.first()[TOKEN_CIPHERTEXT]?.let(cipher::decrypt)

        private companion object {
            val SERVER_BASE_URL = stringPreferencesKey("server_base_url")
            val TOKEN_CIPHERTEXT = stringPreferencesKey("auth_token_ciphertext")
        }
    }
