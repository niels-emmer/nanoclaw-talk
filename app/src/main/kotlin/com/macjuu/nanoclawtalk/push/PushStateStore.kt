package com.macjuu.nanoclawtalk.push

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The pieces of wake-and-speak state that must survive process death: the UnifiedPush
 * endpoint (a push address, never logged or put in a report), the last reply seq that was
 * spoken aloud (the dedupe key shared by foreground speech and the push path) and the last
 * reply seq the user has actually seen in the conversation (so the notification can say how
 * many replies are unread).
 */
@Singleton
class PushStateStore
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val dataStore: DataStore<Preferences> =
            PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("push_state") }

        private val safeData =
            dataStore.data.catch { error ->
                if (error is IOException) emit(emptyPreferences()) else throw error
            }

        val endpoint: Flow<String?> = safeData.map { it[ENDPOINT] }

        suspend fun endpointOnce(): String? = safeData.first()[ENDPOINT]

        suspend fun setEndpoint(value: String?) {
            dataStore.edit { preferences ->
                if (value == null) preferences.remove(ENDPOINT) else preferences[ENDPOINT] = value
            }
        }

        val lastSpokenSeq: Flow<Long> = safeData.map { it[LAST_SPOKEN_SEQ] ?: 0L }

        suspend fun lastSpokenSeqOnce(): Long = safeData.first()[LAST_SPOKEN_SEQ] ?: 0L

        suspend fun setLastSpokenSeq(seq: Long) {
            dataStore.edit { preferences -> preferences[LAST_SPOKEN_SEQ] = seq }
        }

        suspend fun lastSeenSeqOnce(): Long = safeData.first()[LAST_SEEN_SEQ] ?: 0L

        /** Advance the seen marker; it only ever moves forward (a replay never un-sees). */
        suspend fun markSeenThrough(seq: Long) {
            dataStore.edit { preferences ->
                val current = preferences[LAST_SEEN_SEQ] ?: 0L
                if (seq > current) preferences[LAST_SEEN_SEQ] = seq
            }
        }

        private companion object {
            val ENDPOINT = stringPreferencesKey("up_endpoint")
            val LAST_SPOKEN_SEQ = longPreferencesKey("last_spoken_seq")
            val LAST_SEEN_SEQ = longPreferencesKey("last_seen_seq")
        }
    }
