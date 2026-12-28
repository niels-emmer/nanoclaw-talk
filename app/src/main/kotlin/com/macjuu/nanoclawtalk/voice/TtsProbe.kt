package com.macjuu.nanoclawtalk.voice

import android.content.Context
import android.provider.Settings
import android.speech.tts.TextToSpeech
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** What the Voice settings card reports about the device text-to-speech engine. */
data class TtsStatus(
    val available: Boolean,
    val engine: String? = null,
    val englishVoice: Boolean = false,
)

/** Probes the system TTS engine. An interface so the ViewModel can be tested off-device. */
fun interface TtsProbe {
    suspend fun probe(): TtsStatus
}

@Singleton
class AndroidTtsProbe
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : TtsProbe {
        override suspend fun probe(): TtsStatus {
            // Follow the system's preferred engine (the same one the system TTS settings screen
            // shows): bind it explicitly, and only fall back to the default constructor when the
            // preferred package is unset or cannot be bound.
            val preferred =
                try {
                    Settings.Secure.getString(context.contentResolver, Settings.Secure.TTS_DEFAULT_SYNTH)?.trim()
                } catch (_: RuntimeException) {
                    null
                }
            val status = probeEngine(preferred?.takeIf { it.isNotBlank() })
            if (status.available || preferred.isNullOrBlank()) return status
            return probeEngine(null)
        }

        private suspend fun probeEngine(enginePackage: String?): TtsStatus =
            withTimeoutOrNull(PROBE_TIMEOUT_MS) {
                suspendCancellableCoroutine { continuation ->
                    var tts: TextToSpeech? = null
                    var finished = false

                    fun finish(status: TtsStatus) {
                        if (finished) return
                        finished = true
                        try {
                            tts?.shutdown()
                        } catch (_: RuntimeException) {
                            // Engine already gone.
                        }
                        if (continuation.isActive) continuation.resume(status)
                    }

                    continuation.invokeOnCancellation {
                        try {
                            tts?.shutdown()
                        } catch (_: RuntimeException) {
                            // Engine already gone.
                        }
                    }
                    try {
                        val listener =
                            TextToSpeech.OnInitListener { status ->
                                val engine = tts
                                if (status == TextToSpeech.SUCCESS && engine != null) {
                                    val lang =
                                        try {
                                            engine.setLanguage(Locale.US)
                                        } catch (_: RuntimeException) {
                                            TextToSpeech.LANG_NOT_SUPPORTED
                                        }
                                    val english =
                                        lang != TextToSpeech.LANG_MISSING_DATA &&
                                            lang != TextToSpeech.LANG_NOT_SUPPORTED
                                    finish(
                                        TtsStatus(
                                            available = true,
                                            engine = engineLabel(engine.defaultEngine ?: enginePackage),
                                            englishVoice = english,
                                        ),
                                    )
                                } else {
                                    finish(TtsStatus(available = false))
                                }
                            }
                        tts =
                            if (enginePackage != null) {
                                TextToSpeech(context, listener, enginePackage)
                            } else {
                                TextToSpeech(context, listener)
                            }
                    } catch (_: RuntimeException) {
                        finish(TtsStatus(available = false))
                    }
                }
            } ?: TtsStatus(available = false)

        private fun engineLabel(packageName: String?): String? {
            if (packageName.isNullOrBlank()) return null
            return try {
                val pm = context.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
            } catch (_: RuntimeException) {
                packageName
            }
        }

        private companion object {
            const val PROBE_TIMEOUT_MS = 3_000L
        }
    }
