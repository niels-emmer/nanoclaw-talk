package com.macjuu.nanoclawtalk.settings

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import java.net.URLEncoder
import java.util.Base64

/** Result of the ntfy test publish. */
sealed interface NtfyOutcome {
    data object Sent : NtfyOutcome

    data object Unauthorized : NtfyOutcome

    data class HttpError(
        val status: Int,
    ) : NtfyOutcome

    data class Unreachable(
        val message: String,
    ) : NtfyOutcome
}

/**
 * Publishes one opaque test notification to the configured ntfy server/topic. The ntfy Android
 * app (subscribed to the same topic with the user's own credentials) shows it; the app never
 * subscribes or stores incoming notifications itself.
 */
class NtfyApi(
    private val http: HttpClient,
) {
    suspend fun publish(
        credentials: NtfyCredentials,
        message: String,
    ): NtfyOutcome =
        try {
            val url =
                credentials.serverUrl.trimEnd('/') + "/" +
                    URLEncoder.encode(credentials.topic, "UTF-8").replace("+", "%20")
            val auth =
                when {
                    !credentials.token.isNullOrBlank() -> {
                        "Bearer ${credentials.token}"
                    }

                    !credentials.username.isNullOrBlank() && !credentials.password.isNullOrBlank() -> {
                        val raw = "${credentials.username}:${credentials.password}".toByteArray(Charsets.UTF_8)
                        "Basic " + Base64.getEncoder().encodeToString(raw)
                    }

                    else -> {
                        null
                    }
                }
            val response =
                http.post(url) {
                    contentType(ContentType.Text.Plain)
                    if (auth != null) header(HttpHeaders.Authorization, auth)
                    setBody(message)
                }
            val code = response.status.value
            when {
                response.status.isSuccess() -> NtfyOutcome.Sent
                code == 401 || code == 403 -> NtfyOutcome.Unauthorized
                else -> NtfyOutcome.HttpError(code)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NtfyOutcome.Unreachable(e.message ?: e::class.simpleName.orEmpty())
        }
}
