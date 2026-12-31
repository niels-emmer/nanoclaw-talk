package com.macjuu.nanoclawtalk.ui

import java.time.Duration
import java.time.Instant

/** How long ago the host was last active, in the units the state chip shows. */
sealed interface ActivityAge {
    data object Now : ActivityAge

    data class Minutes(
        val value: Long,
    ) : ActivityAge

    data class Hours(
        val value: Long,
    ) : ActivityAge

    data class Days(
        val value: Long,
    ) : ActivityAge
}

/**
 * The model id without a trailing `-YYYYMMDD` date suffix: `claude-sonnet-4-5-20250929` reads
 * as `claude-sonnet-4-5` in the chip.
 */
internal fun shortModelName(model: String): String = model.trim().replace(Regex("-\\d{8}$"), "")

/** The relative age of an ISO-8601 instant, or null when it is missing or unparseable. */
internal fun activityAge(
    iso: String?,
    now: Instant,
): ActivityAge? {
    val then = iso?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return null
    val seconds = Duration.between(then, now).seconds.coerceAtLeast(0)
    return when {
        seconds < 60 -> ActivityAge.Now
        seconds < 3_600 -> ActivityAge.Minutes(seconds / 60)
        seconds < 86_400 -> ActivityAge.Hours(seconds / 3_600)
        else -> ActivityAge.Days(seconds / 86_400)
    }
}
