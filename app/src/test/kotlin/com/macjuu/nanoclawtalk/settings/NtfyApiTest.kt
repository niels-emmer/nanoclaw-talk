package com.macjuu.nanoclawtalk.settings

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.util.Base64

class NtfyApiTest {
    private fun api(
        status: HttpStatusCode = HttpStatusCode.OK,
        capture: (HttpRequestData) -> Unit = {},
    ): NtfyApi {
        val client =
            HttpClient(
                MockEngine { request ->
                    capture(request)
                    respond(
                        content = """{"id":"x"}""",
                        status = status,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            ) {
                expectSuccess = false
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
        return NtfyApi(client)
    }

    private fun creds(
        token: String? = null,
        username: String? = null,
        password: String? = null,
    ) = NtfyCredentials(
        serverUrl = "https://ntfy.example.com/",
        topic = "nanoclaw-topic",
        username = username,
        password = password,
        token = token,
    )

    @Test
    fun `publishes to server-topic with a bearer token when present`() =
        runBlocking {
            var url = ""
            var auth = ""
            var body = ""
            val ntfy =
                api { request ->
                    url = request.url.toString()
                    auth = request.headers[HttpHeaders.Authorization] ?: ""
                    body = (request.body as TextContent).text
                }
            val outcome = ntfy.publish(creds(token = "tk_secret", username = "u", password = "p"), "hello")

            assertEquals(NtfyOutcome.Sent, outcome)
            assertEquals("https://ntfy.example.com/nanoclaw-topic", url)
            assertEquals("Bearer tk_secret", auth)
            assertEquals("hello", body)
        }

    @Test
    fun `falls back to basic auth with username and password`() =
        runBlocking {
            var auth = ""
            val ntfy = api { request -> auth = request.headers[HttpHeaders.Authorization] ?: "" }
            val outcome = ntfy.publish(creds(username = "user", password = "pass"), "hello")

            assertEquals(NtfyOutcome.Sent, outcome)
            val expected = "Basic " + Base64.getEncoder().encodeToString("user:pass".toByteArray())
            assertEquals(expected, auth)
        }

    @Test
    fun `publishes anonymously when no credentials are set`() =
        runBlocking {
            var auth: String? = null
            val ntfy =
                api { request ->
                    auth = request.headers[HttpHeaders.Authorization]
                }
            assertEquals(NtfyOutcome.Sent, ntfy.publish(creds(), "hello"))
            assertEquals(null, auth)
        }

    @Test
    fun `maps 401 and 403 to Unauthorized and other errors accordingly`() =
        runBlocking {
            assertEquals(NtfyOutcome.Unauthorized, api(HttpStatusCode.Unauthorized).publish(creds(), "x"))
            assertEquals(NtfyOutcome.Unauthorized, api(HttpStatusCode.Forbidden).publish(creds(), "x"))
            assertEquals(NtfyOutcome.HttpError(500), api(HttpStatusCode.InternalServerError).publish(creds(), "x"))
        }

    @Test
    fun `network failure maps to Unreachable`() =
        runBlocking {
            val client = HttpClient(MockEngine { throw IOException("no route") })
            val outcome = NtfyApi(client).publish(creds(), "x")
            assertEquals(NtfyOutcome.Unreachable("no route"), outcome)
        }
}
