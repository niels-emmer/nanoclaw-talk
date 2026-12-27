package com.macjuu.nanoclawtalk.push

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Content-free facts about the push wake path for the Diagnostics screen: distributor package,
 * registration/upload booleans, the last wake timestamp and its outcome. Never the endpoint
 * URL, never a reply, never a push payload.
 */
data class PushMetrics(
    val distributor: String? = null,
    val registered: Boolean = false,
    val registrationError: String? = null,
    val endpointUploaded: Boolean = false,
    val endpointUploadError: String? = null,
    val lastMessageAtMs: Long? = null,
    val lastSyncOk: Boolean? = null,
    val lastOutcome: String? = null,
)

object PushDiagnostics {
    private val _metrics = MutableStateFlow(PushMetrics())
    val metrics: StateFlow<PushMetrics> = _metrics.asStateFlow()

    fun update(transform: (PushMetrics) -> PushMetrics) {
        _metrics.update(transform)
    }
}
