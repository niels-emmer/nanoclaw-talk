package com.macjuu.nanoclawtalk.push

import java.net.URI

/**
 * Client-side guard for a distributor-supplied UnifiedPush endpoint before it is stored or
 * sent to the host: HTTPS only, a real host, no credentials, the default port, bounded
 * length. Defence in depth — the host repeats the check against its ntfy host allow-list.
 */
internal fun isAcceptablePushEndpoint(endpoint: String): Boolean {
    if (endpoint.isEmpty() || endpoint.length > MAX_PUSH_ENDPOINT_LENGTH) return false
    val uri =
        try {
            URI(endpoint)
        } catch (_: Exception) {
            return false
        }
    return uri.scheme.equals("https", ignoreCase = true) &&
        !uri.host.isNullOrBlank() &&
        uri.userInfo == null &&
        (uri.port == -1 || uri.port == 443) &&
        uri.path?.startsWith(PUSH_PATH_PREFIX) == true
}

private const val MAX_PUSH_ENDPOINT_LENGTH = 2048
private const val PUSH_PATH_PREFIX = "/up"
