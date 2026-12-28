package com.macjuu.nanoclawtalk.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.macjuu.nanoclawtalk.data.MobileApi
import com.macjuu.nanoclawtalk.voice.TtsEngineOption
import com.macjuu.nanoclawtalk.voice.TtsProbe
import com.macjuu.nanoclawtalk.voice.TtsStatus
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.json.Json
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

/** A MobileApi backed by a Ktor MockEngine for ViewModel tests. */
internal fun mockMobileApi(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): MobileApi {
    val client =
        HttpClient(MockEngine { request -> handler(request) }) {
            expectSuccess = false
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
    return MobileApi(client)
}

internal fun mockNtfyApi(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): NtfyApi {
    val client =
        HttpClient(MockEngine { request -> handler(request) }) {
            expectSuccess = false
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
    return NtfyApi(client)
}

internal class FakeTtsProbe(
    private val engines: List<TtsEngineOption> =
        listOf(
            TtsEngineOption("com.samsung.SMT", "Samsung text-to-speech engine", isSystemDefault = true),
            TtsEngineOption(
                "com.google.android.tts",
                "Speech Recognition and Synthesis from Google",
                isSystemDefault = false,
            ),
        ),
    private val defaultPackage: String? = "com.samsung.SMT",
    private val statusFor: (String?) -> TtsStatus = { pkg ->
        val bound = pkg ?: defaultPackage
        TtsStatus(
            available = true,
            engine = engines.firstOrNull { it.packageName == bound }?.label ?: "Test TTS",
            enginePackage = bound,
            englishVoice = true,
        )
    },
) : TtsProbe {
    val probed = mutableListOf<String?>()

    override fun installedEngines(): List<TtsEngineOption> = engines

    override fun systemDefaultEngine(): String? = defaultPackage

    override suspend fun probe(enginePackage: String?): TtsStatus {
        probed += enginePackage
        return statusFor(enginePackage)
    }
}

internal fun fakeTtsProbe(
    status: TtsStatus = TtsStatus(available = true, engine = "Test TTS", englishVoice = true),
): TtsProbe = FakeTtsProbe(statusFor = { status })
