package com.macjuu.nanoclawtalk.voice

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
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
    val enginePackage: String? = null,
    val englishVoice: Boolean = false,
)

/** One installed text-to-speech engine the user can pick in the Voice card. */
data class TtsEngineOption(
    val packageName: String,
    val label: String,
    val isSystemDefault: Boolean,
)

/** Probes the text-to-speech engines. An interface so the ViewModel can be tested off-device. */
interface TtsProbe {
    /** Every installed TTS engine, system default first. */
    fun installedEngines(): List<TtsEngineOption>

    /** The package the system currently prefers, or null when unset. */
    fun systemDefaultEngine(): String?

    /** Bind [enginePackage] (or the system default when null) and report its availability. */
    suspend fun probe(enginePackage: String? = null): TtsStatus
}

@Singleton
class AndroidTtsProbe
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : TtsProbe {
        override fun systemDefaultEngine(): String? =
            try {
                Settings.Secure
                    .getString(context.contentResolver, Settings.Secure.TTS_DEFAULT_SYNTH)
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
            } catch (_: RuntimeException) {
                null
            }

        override fun installedEngines(): List<TtsEngineOption> {
            val default = systemDefaultEngine()
            val packages =
                queryTtsServices()
                    .mapNotNull { info ->
                        info.serviceInfo?.applicationInfo?.packageName
                            ?: info.resolvePackageName?.takeIf { it.isNotBlank() }
                    }.distinct()
            return packages
                .map { pkg ->
                    TtsEngineOption(
                        packageName = pkg,
                        label = engineLabel(pkg) ?: pkg,
                        isSystemDefault = pkg == default,
                    )
                }.sortedWith(
                    compareByDescending<TtsEngineOption> {
                        it.isSystemDefault
                    }.thenBy { it.label.lowercase() },
                )
        }

        override suspend fun probe(enginePackage: String?): TtsStatus {
            // Bind the chosen engine explicitly; when no choice is stored, use the system's
            // preferred engine. Fall back to the default constructor only if binding fails.
            val preferred = enginePackage ?: systemDefaultEngine()
            val status = probeEngine(preferred)
            if (status.available || preferred == null) return status
            return probeEngine(null)
        }

        private fun queryTtsServices(): List<ResolveInfo> {
            val intent = Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
            return try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.packageManager.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(0L))
                } else {
                    context.packageManager.queryIntentServices(intent, 0)
                }
            } catch (_: RuntimeException) {
                emptyList()
            }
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
                                    val bound = engine.defaultEngine ?: enginePackage
                                    finish(
                                        TtsStatus(
                                            available = true,
                                            engine = engineLabel(bound) ?: bound,
                                            enginePackage = bound,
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
