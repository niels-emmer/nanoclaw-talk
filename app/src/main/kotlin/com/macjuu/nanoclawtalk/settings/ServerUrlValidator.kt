package com.macjuu.nanoclawtalk.settings

import java.net.URI
import java.net.URISyntaxException

/**
 * Validates and normalises the server base URL before it is stored.
 *
 * HTTPS is required off loopback: the token is a bearer credential, and the app
 * talks to a self-hosted host over the tailnet's TLS. Plain HTTP is tolerated for
 * loopback only, for local development on the device.
 *
 * The result is rebuilt from the parsed components rather than echoing the input:
 * userinfo, query and fragment for a base URL are rejected outright so a pasted
 * `https://user:token@host` or `?token=…` can never be persisted in plaintext,
 * and the scheme is normalised to lowercase.
 */
object ServerUrlValidator {
    enum class Reason { EMPTY, MALFORMED, CLEARTEXT }

    sealed interface Result {
        data class Valid(
            val url: String,
        ) : Result

        data class Invalid(
            val reason: Reason,
        ) : Result
    }

    fun validate(raw: String): Result {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return Result.Invalid(Reason.EMPTY)
        val uri =
            try {
                URI(trimmed)
            } catch (_: URISyntaxException) {
                return Result.Invalid(Reason.MALFORMED)
            }
        val scheme = uri.scheme?.lowercase()
        val host = uri.host?.lowercase()
        if (host.isNullOrBlank() || (scheme != "https" && scheme != "http")) {
            return Result.Invalid(Reason.MALFORMED)
        }
        if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) {
            return Result.Invalid(Reason.MALFORMED)
        }
        if (uri.port != -1 && uri.port !in 1..65535) return Result.Invalid(Reason.MALFORMED)
        if (scheme == "http" && !isLoopback(host)) return Result.Invalid(Reason.CLEARTEXT)
        val authority = if (uri.port == -1) host else "$host:${uri.port}"
        val path = uri.rawPath.orEmpty().trimEnd('/')
        return Result.Valid("$scheme://$authority$path")
    }

    /**
     * Loopback spellings the network security config also allows (localhost, 127.0.0.1).
     * `[::1]` is deliberately not accepted: the OS cleartext policy does not list it, so a
     * cleartext connection there would be blocked by the platform after passing here.
     */
    private fun isLoopback(host: String): Boolean = host == "localhost" || host == "127.0.0.1"
}
