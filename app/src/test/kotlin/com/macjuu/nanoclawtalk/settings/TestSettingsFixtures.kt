package com.macjuu.nanoclawtalk.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import java.io.File
import java.util.Base64

/** A deterministic stand-in for the Keystore cipher: test-only, never shipped. */
internal class FakeCipher : CredentialCipher {
    override fun encrypt(plain: String): String? =
        PREFIX + Base64.getEncoder().encodeToString(plain.toByteArray(Charsets.UTF_8))

    override fun decrypt(encoded: String): String? {
        if (!encoded.startsWith(PREFIX)) return null
        return String(Base64.getDecoder().decode(encoded.removePrefix(PREFIX)), Charsets.UTF_8)
    }

    private companion object {
        const val PREFIX = "v1:"
    }
}

internal fun testSettingsRepository(
    file: File,
    scope: CoroutineScope,
    cipher: CredentialCipher = FakeCipher(),
): SettingsRepository {
    val dataStore = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
    return SettingsRepository(dataStore, cipher)
}
