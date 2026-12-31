package com.macjuu.nanoclawtalk.data

/**
 * The read-only host state behind the state chip (D31): which agent answers, with which model,
 * how full its context window is and when it was last active. Informational only — nothing in
 * the app changes host state from here.
 */
data class HostState(
    val agent: String? = null,
    val model: String? = null,
    val contextPercent: Int? = null,
    val container: String? = null,
    val lastActive: String? = null,
)

internal fun HostStateDto.toHostState(): HostState =
    HostState(
        agent = agent?.takeIf { it.isNotBlank() },
        model = model?.takeIf { it.isNotBlank() },
        contextPercent = contextPercent,
        container = container?.takeIf { it.isNotBlank() },
        lastActive = lastActive?.takeIf { it.isNotBlank() },
    )
