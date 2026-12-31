package com.macjuu.nanoclawtalk.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MobileApiTest {
    private fun mockApi(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): MobileApi {
        val client =
            HttpClient(MockEngine { request -> handler(request) }) {
                expectSuccess = false
                install(ContentNegotiation) { json(MobileApi.json) }
            }
        return MobileApi(client)
    }

    private fun bodyText(body: OutgoingContent): String =
        when (body) {
            is TextContent -> body.text
            is OutgoingContent.ByteArrayContent -> body.bytes().toString(Charsets.UTF_8)
            else -> ""
        }

    private fun jsonHeaders() = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    @Test
    fun `submit parses 202 and sends bearer auth to the configured base url`() =
        runBlocking {
            var path = ""
            var auth = ""
            var body = ""
            val api =
                mockApi { request ->
                    path = request.url.encodedPath
                    auth = request.headers[HttpHeaders.Authorization] ?: ""
                    body = bodyText(request.body)
                    respond(
                        content = """{"job_id":"mobile-1","cursor":4}""",
                        status = HttpStatusCode.Accepted,
                        headers = jsonHeaders(),
                    )
                }

            val outcome =
                api.submit(
                    "https://host.example.ts.net/nanoclaw/",
                    "secret-token",
                    SubmitRequest("key-1", "hello", "2026-12-27T09:00:00Z"),
                )

            assertEquals(ApiOutcome.Success(SubmitResponse("mobile-1", 4)), outcome)
            assertEquals("/nanoclaw/webhook/mobile/messages", path)
            assertEquals("Bearer secret-token", auth)
            assertTrue(body.contains("\"idempotency_key\":\"key-1\""))
            assertTrue(body.contains("\"text\":\"hello\""))
        }

    @Test
    fun `events sends the cursor and ignores unknown response fields`() =
        runBlocking {
            var query = ""
            val api =
                mockApi { request ->
                    query = request.url.encodedQuery
                    respond(
                        content =
                            """{"events":[{"seq":3,"type":"reply","text":"hi","timestamp":"t","extra":1,
                               "reply_to":"mobile-1:ag"}],"next_cursor":3,"future_field":true}""",
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders(),
                    )
                }

            val outcome = api.events("https://host.example.ts.net/nanoclaw", "secret-token", after = 2, limit = 5)

            assertEquals(
                ApiOutcome.Success(
                    EventsResponse(
                        events = listOf(EventDto(3, "reply", "hi", "t", replyTo = "mobile-1:ag")),
                        nextCursor = 3,
                    ),
                ),
                outcome,
            )
            assertTrue(query.contains("after=2"))
            assertTrue(query.contains("limit=5"))
        }

    @Test
    fun `registerPush sends both transport and endpoint on the wire`() =
        runBlocking {
            var path = ""
            var auth = ""
            var body = ""
            val api =
                mockApi { request ->
                    path = request.url.encodedPath
                    auth = request.headers[HttpHeaders.Authorization] ?: ""
                    body = bodyText(request.body)
                    respond(
                        content = """{"ok":true,"transport":"unifiedpush"}""",
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders(),
                    )
                }

            val outcome =
                api.registerPush(
                    "https://host.example.ts.net/nanoclaw",
                    "secret-token",
                    "https://ntfy.example.test/upAbCdEfGhIjKl?up=1",
                )

            assertEquals(ApiOutcome.Success(PushRegistrationResponse(ok = true)), outcome)
            assertEquals("/nanoclaw/webhook/mobile/push", path)
            assertEquals("Bearer secret-token", auth)
            // The host rejects a body without "transport"; serde must not drop the field.
            assertTrue(body.contains("\"transport\":\"unifiedpush\""))
            assertTrue(body.contains("\"endpoint\":\"https://ntfy.example.test/upAbCdEfGhIjKl?up=1\""))
        }

    @Test
    fun `notificationsConfig parses the host ntfy settings with bearer auth`() =
        runBlocking {
            var path = ""
            var auth = ""
            val api =
                mockApi { request ->
                    path = request.url.encodedPath
                    auth = request.headers[HttpHeaders.Authorization] ?: ""
                    respond(
                        content =
                            """{"ntfy":{"server":"https://ntfy.example.test","topic":"nanoclaw-topic",
                               "token":"tk_write","username":"ntfy-user"}}""",
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders(),
                    )
                }

            val outcome = api.notificationsConfig("https://host.example.ts.net/nanoclaw/", "secret-token")

            assertEquals(
                ApiOutcome.Success(
                    NotificationsConfigResponse(
                        HostNtfyConfig(
                            server = "https://ntfy.example.test",
                            topic = "nanoclaw-topic",
                            token = "tk_write",
                            username = "ntfy-user",
                        ),
                    ),
                ),
                outcome,
            )
            assertEquals("/nanoclaw/webhook/mobile/notifications", path)
            assertEquals("Bearer secret-token", auth)
        }

    @Test
    fun `401 maps to Unauthorized and 500 to HttpError`() =
        runBlocking {
            val unauthorized = mockApi { respond(content = "", status = HttpStatusCode.Unauthorized) }
            assertEquals(ApiOutcome.Unauthorized, unauthorized.events("https://h", "t", 0))

            val failing = mockApi { respond(content = "", status = HttpStatusCode.InternalServerError) }
            assertEquals(ApiOutcome.HttpError(500), failing.events("https://h", "t", 0))
        }

    @Test
    fun `submit omits reaction for ordinary messages and sends it for reactions`() =
        runBlocking {
            val bodies = mutableListOf<String>()
            val api =
                mockApi { request ->
                    bodies.add(bodyText(request.body))
                    respond(
                        content = """{"job_id":"mobile-1","cursor":1}""",
                        status = HttpStatusCode.Accepted,
                        headers = jsonHeaders(),
                    )
                }

            api.submit("https://host.example.ts.net/nanoclaw", "t", SubmitRequest("key-1", "hello", "t1"))
            api.submit(
                "https://host.example.ts.net/nanoclaw",
                "t",
                SubmitRequest("key-2", "Reacted 👍", "t2", ReactionDto("👍", 3)),
            )

            assertFalse(bodies[0].contains("reaction"))
            assertTrue(bodies[1].contains("\"reaction\":{\"emoji\":\"👍\",\"target_seq\":3}"))
        }

    @Test
    fun `events parse the reaction echo on a user event`() =
        runBlocking {
            val api =
                mockApi {
                    respond(
                        content =
                            """{"events":[{"seq":4,"type":"user","text":"Reacted ✅","timestamp":"t4",
                               "client_key":"k","reaction":{"emoji":"✅","target_seq":3}}],
                               "next_cursor":4}""",
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders(),
                    )
                }

            val outcome = api.events("https://host.example.ts.net/nanoclaw", "t", after = 3)

            assertEquals(
                ApiOutcome.Success(
                    EventsResponse(
                        events =
                            listOf(
                                EventDto(
                                    4,
                                    "user",
                                    "Reacted ✅",
                                    "t4",
                                    clientKey = "k",
                                    reaction = ReactionDto("✅", 3),
                                ),
                            ),
                        nextCursor = 4,
                    ),
                ),
                outcome,
            )
        }

    @Test
    fun `submit sends an attachment and ordinary messages omit the field`() =
        runBlocking {
            val bodies = mutableListOf<String>()
            val api =
                mockApi { request ->
                    bodies.add(bodyText(request.body))
                    respond(
                        content = """{"job_id":"j","cursor":1}""",
                        status = HttpStatusCode.Accepted,
                        headers = jsonHeaders(),
                    )
                }

            api.submit("https://h", "t", SubmitRequest("key-1", "hello", "t1"))
            api.submit(
                "https://h",
                "t",
                SubmitRequest(
                    "key-2",
                    "",
                    "t2",
                    attachments = listOf(AttachmentDto("photo-1.jpg", "image/jpeg", 4, "AQIDBA==")),
                ),
            )

            assertFalse(bodies[0].contains("attachments"))
            assertTrue(
                bodies[1].contains(
                    "\"attachments\":[{\"name\":\"photo-1.jpg\",\"mimeType\":\"image/jpeg\"," +
                        "\"size\":4,\"data\":\"AQIDBA==\"}]",
                ),
            )
            assertTrue(bodies[1].contains("\"text\":\"\""))
        }

    @Test
    fun `events parse attachment references`() =
        runBlocking {
            val api =
                mockApi {
                    respond(
                        content =
                            """{"events":[{"seq":2,"type":"user","text":"","timestamp":"t2",
                               "attachments":[{"name":"photo-1.jpg","mimeType":"image/jpeg"}]}],"next_cursor":2}""",
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders(),
                    )
                }

            val outcome = api.events("https://host.example.ts.net/nanoclaw", "t", after = 1)

            assertEquals(
                ApiOutcome.Success(
                    EventsResponse(
                        events =
                            listOf(
                                EventDto(
                                    2,
                                    "user",
                                    "",
                                    "t2",
                                    attachments = listOf(AttachmentDto("photo-1.jpg", "image/jpeg")),
                                ),
                            ),
                        nextCursor = 2,
                    ),
                ),
                outcome,
            )
        }

    @Test
    fun `attachment downloads the stored image bytes with bearer auth and query params`() =
        runBlocking {
            var path = ""
            var query = ""
            var auth = ""
            val bytes = byteArrayOf(1, 2, 3)
            val api =
                mockApi { request ->
                    path = request.url.encodedPath
                    query = request.url.encodedQuery
                    auth = request.headers[HttpHeaders.Authorization] ?: ""
                    respond(
                        content = bytes,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "image/jpeg"),
                    )
                }

            val outcome = api.attachment("https://host.example.ts.net/nanoclaw/", "secret-token", 4, "photo-1.jpg")

            assertTrue(outcome is ApiOutcome.Success)
            assertEquals(bytes.toList(), (outcome as ApiOutcome.Success).value.toList())
            assertEquals("/nanoclaw/webhook/mobile/attachments", path)
            assertEquals("Bearer secret-token", auth)
            assertTrue(query.contains("seq=4"))
            assertTrue(query.contains("name=photo-1.jpg"))
        }

    @Test
    fun `answer posts the question id and option value and parses 202`() =
        runBlocking {
            var path = ""
            var auth = ""
            var body = ""
            val api =
                mockApi { request ->
                    path = request.url.encodedPath
                    auth = request.headers[HttpHeaders.Authorization] ?: ""
                    body = bodyText(request.body)
                    respond(
                        content = """{"ok":true}""",
                        status = HttpStatusCode.Accepted,
                        headers = jsonHeaders(),
                    )
                }

            val outcome = api.answer("https://host.example.ts.net/nanoclaw/", "secret-token", "msg-1", "talk-1")

            assertTrue(outcome is ApiOutcome.Success)
            assertEquals("/nanoclaw/webhook/mobile/answer", path)
            assertEquals("Bearer secret-token", auth)
            assertEquals("""{"question_id":"msg-1","value":"talk-1"}""", body)
        }

    @Test
    fun `events parse a question event with its title and options`() =
        runBlocking {
            val api =
                mockApi {
                    respond(
                        content =
                            """{"events":[
                                {"seq":3,"type":"question","text":"Which repo?","timestamp":"t3",
                                 "question_id":"msg-1","title":"Pick a repo",
                                 "options":[{"label":"Talk","value":"talk-1"},{"label":"Other","value":"other-2"}]}
                            ],"next_cursor":3}""",
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders(),
                    )
                }

            val outcome = api.events("https://host", "token", after = 0)

            val event = (outcome as ApiOutcome.Success).value.events.single()
            assertEquals("question", event.type)
            assertEquals("msg-1", event.questionId)
            assertEquals("Pick a repo", event.title)
            assertEquals("Which repo?", event.text)
            assertEquals(listOf("Talk", "Other"), event.options.map { it.label })
            assertEquals(listOf("talk-1", "other-2"), event.options.map { it.value })
        }

    @Test
    fun `cancel posts with bearer auth and parses whether a turn was running`() =
        runBlocking {
            var path = ""
            var auth = ""
            val api =
                mockApi { request ->
                    path = request.url.encodedPath
                    auth = request.headers[HttpHeaders.Authorization] ?: ""
                    respond(
                        content = """{"cancelled":true}""",
                        status = HttpStatusCode.Accepted,
                        headers = jsonHeaders(),
                    )
                }

            val outcome = api.cancel("https://host.example.ts.net/nanoclaw/", "secret-token")

            assertEquals(ApiOutcome.Success(CancelResponse(cancelled = true)), outcome)
            assertEquals("/nanoclaw/webhook/mobile/cancel", path)
            assertEquals("Bearer secret-token", auth)
        }

    @Test
    fun `events parse a status event without a text field`() =
        runBlocking {
            val api =
                mockApi {
                    respond(
                        content =
                            """{"events":[
                                {"seq":9,"type":"status","state":"cancelled","timestamp":"t9"}
                            ],"next_cursor":9}""",
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders(),
                    )
                }

            val event = (api.events("https://host", "token", after = 0) as ApiOutcome.Success).value.events.single()

            assertEquals("status", event.type)
            assertEquals("cancelled", event.state)
            assertEquals("", event.text)
        }

    @Test
    fun `a transport failure maps to Unreachable`() =
        runBlocking {
            val api = mockApi { throw java.io.IOException("no route to host") }
            val outcome = api.submit("https://h", "t", SubmitRequest("k", "x", "t"))
            assertTrue(outcome is ApiOutcome.Unreachable)
        }

    @Test
    fun `a 2xx with an unparseable body maps to Malformed`() =
        runBlocking {
            val api =
                mockApi {
                    respond(content = "not json", status = HttpStatusCode.OK, headers = jsonHeaders())
                }
            val outcome = api.events("https://host.example.ts.net/nanoclaw", "secret-token", after = 0)
            assertTrue(outcome is ApiOutcome.Malformed)
        }
}
