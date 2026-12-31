package com.macjuu.nanoclawtalk.data

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.ContentConvertException
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.IOException

/**
 * A reaction sent alongside the readable [SubmitRequest.text]: the emoji and the server seq of
 * the reply it targets. The host stores it on the inbound row and echoes it on the `user` event,
 * so the app can show the emoji on the target bubble instead of a separate chat bubble.
 */
@Serializable
data class ReactionDto(
    val emoji: String,
    @SerialName("target_seq") val targetSeq: Long,
)

/**
 * One image attachment. On upload `data` carries the base64 JPEG; on an event only `name` and
 * `mimeType` are sent and the bytes are fetched with [MobileApi.attachment] by the event seq.
 */
@Serializable
data class AttachmentDto(
    val name: String,
    val mimeType: String,
    val size: Long = 0,
    val data: String? = null,
)

@Serializable
data class SubmitRequest(
    @SerialName("idempotency_key") val idempotencyKey: String,
    val text: String,
    @SerialName("client_timestamp") val clientTimestamp: String,
    /** Present only for reactions; omitted (not null) on the wire for ordinary messages. */
    val reaction: ReactionDto? = null,
    /** At most one image (D19); the empty default keeps ordinary messages unchanged on the wire. */
    val attachments: List<AttachmentDto> = emptyList(),
    /** The session this turn belongs to (D33); omitted when unknown (the host's active one). */
    @SerialName("session_id") val sessionId: String? = null,
)

/** One session of the mobile thread: an active conversation and its closed history (D33). */
@Serializable
data class SessionDto(
    val id: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("last_active") val lastActive: String? = null,
    val active: Boolean = false,
)

/** GET /webhook/mobile/sessions — every session of this mobile thread, newest first. */
@Serializable
data class SessionsResponse(
    val sessions: List<SessionDto> = emptyList(),
)

/** POST /webhook/mobile/sessions — the freshly started active session (the app's New session). */
@Serializable
data class NewSessionResponse(
    val session: SessionDto,
)

@Serializable
data class SubmitResponse(
    @SerialName("job_id") val jobId: String,
    val cursor: Long,
)

@Serializable
data class EventDto(
    val seq: Long,
    val type: String,
    /** Absent on a `status` event, which carries [state] instead. */
    val text: String = "",
    val timestamp: String,
    @SerialName("client_key") val clientKey: String? = null,
    @SerialName("reply_to") val replyTo: String? = null,
    /** Set on a `user` event that was a reaction: show it on [ReactionDto.targetSeq], not as a bubble. */
    val reaction: ReactionDto? = null,
    /** Set on a `user` event that carried an image; fetch the bytes by this event's seq. */
    val attachments: List<AttachmentDto> = emptyList(),
    /** Set on a `question` event (the agent's ask_user_question card): its id, title, options. */
    @SerialName("question_id") val questionId: String? = null,
    val title: String? = null,
    val options: List<QuestionOptionDto> = emptyList(),
    /** Set on a `status` event: what happened to the turn (`cancelled`). */
    val state: String? = null,
)

/** The result of stopping the running turn (POST /webhook/mobile/cancel). */
@Serializable
data class CancelResponse(
    /** False when nothing was running — the turn may already have finished. */
    val cancelled: Boolean = false,
)

/** One answer button of an agent question: the label shown and the value sent back. */
@Serializable
data class QuestionOptionDto(
    val label: String,
    val value: String,
)

/** The app's answer to an agent question (POST /webhook/mobile/answer). */
@Serializable
data class AnswerRequest(
    @SerialName("question_id") val questionId: String,
    val value: String,
)

@Serializable
data class AnswerResponse(
    val ok: Boolean = true,
)

@Serializable
data class EventsResponse(
    val events: List<EventDto>,
    @SerialName("next_cursor") val nextCursor: Long,
)

/**
 * Register the UnifiedPush endpoint with the host (wake-and-speak).
 * `transport` deliberately has no default: kotlinx.serialization omits default values, and
 * the host requires the field to be present on the wire.
 */
@Serializable
data class PushRegistrationRequest(
    val transport: String,
    val endpoint: String,
)

@Serializable
data class PushRegistrationResponse(
    val ok: Boolean = true,
)

/** The ntfy settings the host is configured with (GET /webhook/mobile/notifications). */
@Serializable
data class HostNtfyConfig(
    val server: String? = null,
    val topic: String? = null,
    val token: String? = null,
    val username: String? = null,
)

@Serializable
data class NotificationsConfigResponse(
    val ntfy: HostNtfyConfig? = null,
)

/** GET /webhook/mobile/state — the read-only at-a-glance state behind the state chip (D31). */
@Serializable
data class HostStateDto(
    @SerialName("session_id") val sessionId: String? = null,
    val agent: String? = null,
    val provider: String? = null,
    val model: String? = null,
    @SerialName("context_tokens") val contextTokens: Long? = null,
    @SerialName("context_max") val contextMax: Long? = null,
    @SerialName("context_percent") val contextPercent: Int? = null,
    val container: String? = null,
    @SerialName("last_active") val lastActive: String? = null,
)

/** Result of one call to the host, with the failure kinds the UI treats differently. */
sealed interface ApiOutcome<out T> {
    data class Success<T>(
        val value: T,
    ) : ApiOutcome<T>

    data object Unauthorized : ApiOutcome<Nothing>

    data class HttpError(
        val status: Int,
    ) : ApiOutcome<Nothing>

    data class Unreachable(
        val message: String,
    ) : ApiOutcome<Nothing>

    /** A 2xx the client cannot parse — host and app disagree on the schema. Not retried blindly. */
    data class Malformed(
        val message: String,
    ) : ApiOutcome<Nothing>
}

/**
 * Talks to the nanoclaw `mobile` channel. The base URL is the configured server URL
 * (e.g. `https://host.tailnet.ts.net/nanoclaw`); endpoints live under `/webhook/mobile/`.
 */
class MobileApi(
    private val http: HttpClient,
) {
    suspend fun submit(
        baseUrl: String,
        token: String,
        request: SubmitRequest,
    ): ApiOutcome<SubmitResponse> =
        execute {
            http.post(baseUrl.trimEnd('/') + "/webhook/mobile/messages") {
                header(HttpHeaders.Authorization, "Bearer $token")
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        }

    /**
     * Replay events of the given session (D33). `session == null` reads the host's active
     * session, which is the pre-session behaviour.
     */
    suspend fun events(
        baseUrl: String,
        token: String,
        after: Long,
        limit: Int = 50,
        session: String? = null,
    ): ApiOutcome<EventsResponse> =
        execute {
            http.get(baseUrl.trimEnd('/') + "/webhook/mobile/events") {
                header(HttpHeaders.Authorization, "Bearer $token")
                parameter("after", after)
                parameter("limit", limit)
                parameter("session", session)
            }
        }

    /** Every session of this mobile thread (GET /webhook/mobile/sessions), newest first. */
    suspend fun sessions(
        baseUrl: String,
        token: String,
    ): ApiOutcome<SessionsResponse> =
        execute {
            http.get(baseUrl.trimEnd('/') + "/webhook/mobile/sessions") {
                header(HttpHeaders.Authorization, "Bearer $token")
            }
        }

    /** Start a fresh session (POST /webhook/mobile/sessions): the old one becomes history. */
    suspend fun newSession(
        baseUrl: String,
        token: String,
    ): ApiOutcome<NewSessionResponse> =
        execute {
            http.post(baseUrl.trimEnd('/') + "/webhook/mobile/sessions") {
                header(HttpHeaders.Authorization, "Bearer $token")
            }
        }

    /** Download a stored image attachment (GET /webhook/mobile/attachments). */
    suspend fun attachment(
        baseUrl: String,
        token: String,
        seq: Long,
        name: String,
        session: String? = null,
    ): ApiOutcome<ByteArray> =
        execute {
            http.get(baseUrl.trimEnd('/') + "/webhook/mobile/attachments") {
                header(HttpHeaders.Authorization, "Bearer $token")
                parameter("seq", seq)
                parameter("name", name)
                parameter("session", session)
            }
        }

    suspend fun registerPush(
        baseUrl: String,
        token: String,
        endpoint: String,
    ): ApiOutcome<PushRegistrationResponse> =
        execute {
            http.post(baseUrl.trimEnd('/') + "/webhook/mobile/push") {
                header(HttpHeaders.Authorization, "Bearer $token")
                contentType(ContentType.Application.Json)
                setBody(PushRegistrationRequest(transport = "unifiedpush", endpoint = endpoint))
            }
        }

    /**
     * Answer an agent question (POST /webhook/mobile/answer): the host resolves its pending
     * ask_user_question with this option value. 404 means the question is gone (answered
     * elsewhere or expired) — the card is stale.
     */
    suspend fun answer(
        baseUrl: String,
        token: String,
        questionId: String,
        value: String,
    ): ApiOutcome<AnswerResponse> =
        execute {
            http.post(baseUrl.trimEnd('/') + "/webhook/mobile/answer") {
                header(HttpHeaders.Authorization, "Bearer $token")
                contentType(ContentType.Application.Json)
                setBody(AnswerRequest(questionId, value))
            }
        }

    /**
     * Stop the turn that is running (POST /webhook/mobile/cancel). The host drops the claimed
     * inputs, kills the container and records a `status` event, which the next sync applies.
     */
    suspend fun cancel(
        baseUrl: String,
        token: String,
        session: String? = null,
    ): ApiOutcome<CancelResponse> =
        execute {
            http.post(baseUrl.trimEnd('/') + "/webhook/mobile/cancel") {
                header(HttpHeaders.Authorization, "Bearer $token")
                parameter("session", session)
            }
        }

    /**
     * The read-only host state (agent, model, context window, last activity) for the chip;
     * `session == null` is the active session, otherwise the named one.
     */
    suspend fun state(
        baseUrl: String,
        token: String,
        session: String? = null,
    ): ApiOutcome<HostStateDto> =
        execute {
            http.get(baseUrl.trimEnd('/') + "/webhook/mobile/state") {
                header(HttpHeaders.Authorization, "Bearer $token")
                parameter("session", session)
            }
        }

    /** The host's current ntfy settings, used to prefill the Notifications card. */
    suspend fun notificationsConfig(
        baseUrl: String,
        token: String,
    ): ApiOutcome<NotificationsConfigResponse> =
        execute {
            http.get(baseUrl.trimEnd('/') + "/webhook/mobile/notifications") {
                header(HttpHeaders.Authorization, "Bearer $token")
            }
        }

    /** Clear the stored UnifiedPush endpoint on the host (distributor unregistered us). */
    suspend fun clearPush(
        baseUrl: String,
        token: String,
    ): ApiOutcome<PushRegistrationResponse> =
        execute {
            http.delete(baseUrl.trimEnd('/') + "/webhook/mobile/push") {
                header(HttpHeaders.Authorization, "Bearer $token")
            }
        }

    private suspend inline fun <reified T> execute(block: () -> HttpResponse): ApiOutcome<T> =
        try {
            val response = block()
            when {
                response.status.isSuccess() -> ApiOutcome.Success(response.body<T>())
                response.status.value == 401 -> ApiOutcome.Unauthorized
                else -> ApiOutcome.HttpError(response.status.value)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            ApiOutcome.Unreachable(e.message ?: "network error")
        } catch (e: SerializationException) {
            ApiOutcome.Malformed(e.message ?: "malformed response")
        } catch (e: ContentConvertException) {
            ApiOutcome.Malformed(e.message ?: "malformed response")
        } catch (e: Exception) {
            // Timeouts and other transport failures; both mean "try again later".
            ApiOutcome.Unreachable(e.message ?: e::class.simpleName.orEmpty())
        }

    companion object {
        /**
         * `explicitNulls = false` keeps a null `reaction` off the wire entirely, so an ordinary
         * message is byte-for-byte the request the v1 host already accepts.
         */
        val json: Json =
            Json {
                ignoreUnknownKeys = true
                explicitNulls = false
            }

        fun defaultHttpClient(): HttpClient =
            HttpClient(OkHttp) {
                expectSuccess = false
                install(ContentNegotiation) {
                    json(json)
                }
                install(HttpTimeout) {
                    connectTimeoutMillis = 15_000
                    requestTimeoutMillis = 30_000
                    socketTimeoutMillis = 30_000
                }
            }
    }
}
