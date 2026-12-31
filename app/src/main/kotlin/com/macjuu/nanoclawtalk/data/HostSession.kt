package com.macjuu.nanoclawtalk.data

/**
 * One session of the mobile thread (D33): the host's sequential contexts. Exactly one session
 * is [active] — new turns go there; an older session is closed history the app can still read.
 */
data class HostSession(
    val id: String,
    val createdAt: String,
    val lastActive: String? = null,
    val active: Boolean = false,
)

internal fun SessionDto.toHostSession(): HostSession =
    HostSession(
        id = id,
        createdAt = createdAt,
        lastActive = lastActive?.takeIf { it.isNotBlank() },
        active = active,
    )
