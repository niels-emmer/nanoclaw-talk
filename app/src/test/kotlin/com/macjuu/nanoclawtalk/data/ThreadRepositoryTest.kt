package com.macjuu.nanoclawtalk.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.macjuu.nanoclawtalk.settings.SettingsRepository
import com.macjuu.nanoclawtalk.settings.testSettingsRepository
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ThreadRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var database: ThreadDatabase
    private lateinit var dao: ThreadDao

    private class RecordingScheduler : SendScheduler {
        data class Call(
            val key: String,
            val replace: Boolean,
        )

        val calls = mutableListOf<Call>()
        val keys: List<String> get() = calls.map { it.key }

        override fun enqueue(
            idempotencyKey: String,
            replace: Boolean,
        ) {
            calls.add(Call(idempotencyKey, replace))
        }
    }

    private val scheduler = RecordingScheduler()

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher())
        database =
            Room
                .inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    ThreadDatabase::class.java,
                ).allowMainThreadQueries()
                .build()
        dao = database.threadDao()
    }

    @After
    fun tearDown() {
        database.close()
        scope.cancel()
    }

    private fun settingsRepository(): SettingsRepository {
        val file = File(tempFolder.root, "settings-${UUID.randomUUID()}.preferences_pb")
        return testSettingsRepository(file, scope)
    }

    private fun bodyText(body: OutgoingContent): String =
        when (body) {
            is TextContent -> body.text
            is OutgoingContent.ByteArrayContent -> body.bytes().toString(Charsets.UTF_8)
            else -> ""
        }

    private fun jsonHeaders() = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    private fun seededRepository(
        settings: SettingsRepository,
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): ThreadRepository {
        val client =
            HttpClient(MockEngine { request -> handler(request) }) {
                expectSuccess = false
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
        return ThreadRepository(MobileApi(client), settings, dao, scheduler)
    }

    /** A fake host: accepts every submit, answers events from the given script, one script entry per page. */
    private fun scriptedHost(
        pages: List<String>,
        onRequest: (HttpRequestData, String) -> Unit = { _, _ -> },
    ): suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
        { request ->
            val path = request.url.encodedPath
            if (path.endsWith("/webhook/mobile/messages")) {
                onRequest(request, bodyText(request.body))
                respond(
                    content = """{"job_id":"mobile-1","cursor":0}""",
                    status = HttpStatusCode.Accepted,
                    headers = jsonHeaders(),
                )
            } else {
                val after = request.url.parameters["after"]?.toLongOrNull() ?: 0
                val page =
                    pages.firstOrNull { p ->
                        val from =
                            Regex("\"from\":(\\d+)")
                                .find(p)
                                ?.groupValues
                                ?.get(1)
                                ?.toLongOrNull() ?: 0
                        from == after
                    } ?: """{"events":[],"next_cursor":$after}"""
                onRequest(request, after.toString())
                respond(
                    content = page.replace(Regex("\"from\":\\d+,?"), ""),
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders(),
                )
            }
        }

    private suspend fun configuredSettings(): SettingsRepository {
        val settings = settingsRepository()
        settings.save("https://host.example.ts.net/nanoclaw", "test-token")
        return settings
    }

    @Test
    fun `send queues a pending turn, schedules it, and exposes it optimistically`() =
        runBlocking {
            val repository = seededRepository(configuredSettings(), scriptedHost(emptyList()))
            val key = repository.send("  hello host  ")!!

            assertTrue(key.isNotBlank())
            assertEquals(listOf(key), scheduler.keys)
            val turn = dao.pendingTurn(key)
            assertEquals("hello host", turn?.text)
            assertEquals(PendingStatus.QUEUED, turn?.status)
            val items = repository.items.first()
            assertEquals(1, items.size)
            assertEquals(Sender.USER, items.single().sender)
            assertEquals(PendingVisual.SENDING, items.single().pending)
        }

    @Test
    fun `a successful turn is replaced by the server event and the reply is synced`() =
        runBlocking {
            val bodies = mutableListOf<String>()
            val page =
                """{"events":[
                    {"seq":2,"type":"user","text":"hello host","timestamp":"t2","client_key":"CLIENT_KEY"},
                    {"seq":3,"type":"reply","text":"hi back","timestamp":"t3"}
                ],"next_cursor":3}"""
            val settings = configuredSettings()
            val client =
                HttpClient(
                    MockEngine { request ->
                        val path = request.url.encodedPath
                        if (path.endsWith("/webhook/mobile/messages")) {
                            val body = bodyText(request.body)
                            bodies.add(body)
                            // Swap in the real client key from the request so the user event matches.
                            respond(
                                content = """{"job_id":"mobile-1","cursor":0}""",
                                status = HttpStatusCode.Accepted,
                                headers = jsonHeaders(),
                            )
                        } else {
                            val key =
                                Regex("\"idempotency_key\":\"([^\"]+)\"")
                                    .find(bodies.first())
                                    ?.groupValues
                                    ?.get(1)
                                    .orEmpty()
                            respond(
                                content = page.replace("CLIENT_KEY", key),
                                status = HttpStatusCode.OK,
                                headers = jsonHeaders(),
                            )
                        }
                    },
                ) {
                    expectSuccess = false
                    install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
                }
            val repository = ThreadRepository(MobileApi(client), settings, dao, scheduler)
            val key = repository.send("hello host")!!

            val result = repository.processPendingTurn(key)

            assertEquals(ThreadRepository.ProcessResult.DONE, result)
            assertEquals(1, bodies.size)
            val items = repository.items.first()
            assertEquals(listOf(Sender.USER, Sender.REPLY), items.map { it.sender })
            assertEquals(listOf("hello host", "hi back"), items.map { it.text })
            assertTrue(items.all { it.pending == null })
            assertNull(dao.pendingTurn(key))
            assertEquals(3L, dao.cursor())
            assertEquals(SyncStatus.Idle, repository.syncStatus.value)
        }

    @Test
    fun `a retry after an unreachable host reuses the same idempotency key`() =
        runBlocking {
            var calls = 0
            val bodies = mutableListOf<String>()
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { request ->
                    if (request.url.encodedPath.endsWith("/messages")) {
                        calls += 1
                        bodies.add(bodyText(request.body))
                        if (calls == 1) throw java.io.IOException("no route to host")
                        respond(
                            content = """{"job_id":"mobile-1","cursor":0}""",
                            status = HttpStatusCode.Accepted,
                            headers = jsonHeaders(),
                        )
                    } else {
                        respond(
                            content = """{"events":[],"next_cursor":0}""",
                            status = HttpStatusCode.OK,
                            headers = jsonHeaders(),
                        )
                    }
                }
            val repository = seededRepository(configuredSettings(), handler)
            val key = repository.send("again")!!

            assertEquals(ThreadRepository.ProcessResult.RETRY, repository.processPendingTurn(key))
            assertEquals(PendingStatus.QUEUED, dao.pendingTurn(key)?.status)
            assertTrue(repository.syncStatus.value is SyncStatus.Unreachable)

            assertEquals(ThreadRepository.ProcessResult.DONE, repository.processPendingTurn(key))
            assertEquals(2, bodies.size)
            assertTrue(bodies[0].contains(key))
            assertTrue(bodies[1].contains(key))
            assertEquals(PendingStatus.SUBMITTED, dao.pendingTurn(key)?.status)
        }

    @Test
    fun `401 marks the turn failed and reports an auth error`() =
        runBlocking {
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { respond(content = "", status = HttpStatusCode.Unauthorized) }
            val repository = seededRepository(configuredSettings(), handler)
            val key = repository.send("unauthorized")!!

            assertEquals(ThreadRepository.ProcessResult.PERMANENT, repository.processPendingTurn(key))
            assertEquals(PendingStatus.FAILED, dao.pendingTurn(key)?.status)
            assertEquals(SyncStatus.AuthError, repository.syncStatus.value)
            val item = repository.items.first().single()
            assertEquals(PendingVisual.FAILED, item.pending)
        }

    @Test
    fun `without settings the turn fails as setup and sync asks for setup`() =
        runBlocking {
            val repository = seededRepository(settingsRepository(), scriptedHost(emptyList()))
            val key = repository.send("no host yet")!!

            assertEquals(ThreadRepository.ProcessResult.PERMANENT, repository.processPendingTurn(key))
            assertEquals(PendingStatus.FAILED, dao.pendingTurn(key)?.status)
            assertEquals(SyncStatus.NeedsSetup, repository.syncStatus.value)
            assertFalse(repository.sync())
            assertEquals(SyncStatus.NeedsSetup, repository.syncStatus.value)
            assertEquals(listOf("no host yet"), repository.items.first().map { it.text })
        }

    @Test
    fun `retryFailed re-queues failed turns and schedules them again`() =
        runBlocking {
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { respond(content = "", status = HttpStatusCode.BadRequest) }
            val repository = seededRepository(configuredSettings(), handler)
            val key = repository.send("bad")!!
            repository.processPendingTurn(key)
            assertEquals(PendingStatus.FAILED, dao.pendingTurn(key)?.status)

            repository.retryFailed()

            assertEquals(PendingStatus.QUEUED, dao.pendingTurn(key)?.status)
            assertEquals(2, scheduler.keys.count { it == key })
            assertTrue(scheduler.calls.last().replace)
        }

    @Test
    fun `sync paginates by cursor until the host has nothing newer`() =
        runBlocking {
            val asks = mutableListOf<Long>()
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { request ->
                    val after = request.url.parameters["after"]?.toLongOrNull() ?: 0
                    asks.add(after)
                    val body =
                        when (after) {
                            0L -> {
                                """{"events":[{"seq":2,"type":"user","text":"one","timestamp":"t2"}],""" +
                                    """"next_cursor":2}"""
                            }

                            2L -> {
                                """{"events":[{"seq":3,"type":"reply","text":"two","timestamp":"t3"}],""" +
                                    """"next_cursor":3}"""
                            }

                            else -> {
                                """{"events":[],"next_cursor":$after}"""
                            }
                        }
                    respond(content = body, status = HttpStatusCode.OK, headers = jsonHeaders())
                }
            val repository = seededRepository(configuredSettings(), handler)

            assertTrue(repository.sync())
            assertEquals(listOf(0L, 2L, 3L), asks)
            assertEquals(3L, dao.cursor())
            assertEquals(listOf("one", "two"), dao.messages().first().map { it.text })
            assertEquals(SyncStatus.Idle, repository.syncStatus.value)
        }

    @Test
    fun `a 5xx keeps the turn queued for retry and a 429 is retryable`() =
        runBlocking {
            var calls = 0
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { request ->
                    if (request.url.encodedPath.endsWith("/messages")) {
                        calls += 1
                        respond(
                            content = "",
                            status =
                                if (calls == 1) {
                                    HttpStatusCode.ServiceUnavailable
                                } else {
                                    HttpStatusCode.TooManyRequests
                                },
                            headers = jsonHeaders(),
                        )
                    } else {
                        respond(
                            content = """{"events":[],"next_cursor":0}""",
                            status = HttpStatusCode.OK,
                            headers = jsonHeaders(),
                        )
                    }
                }
            val repository = seededRepository(configuredSettings(), handler)
            val key = repository.send("later")!!

            assertEquals(ThreadRepository.ProcessResult.RETRY, repository.processPendingTurn(key))
            assertEquals(PendingStatus.QUEUED, dao.pendingTurn(key)?.status)
            assertEquals(ThreadRepository.ProcessResult.RETRY, repository.processPendingTurn(key))
            assertEquals(PendingStatus.QUEUED, dao.pendingTurn(key)?.status)
        }

    @Test
    fun `over-long text is rejected before queueing`() =
        runBlocking {
            val repository = seededRepository(configuredSettings(), scriptedHost(emptyList()))
            assertNull(repository.send("x".repeat(ThreadRepository.MAX_MESSAGE_LENGTH + 1)))
            assertNull(repository.send("   "))
            assertTrue(scheduler.keys.isEmpty())
            assertTrue(dao.pendingTurnsOnce().isEmpty())
        }

    @Test
    fun `the cursor advances only by events actually applied, not by next_cursor alone`() =
        runBlocking {
            val asks = mutableListOf<Long>()
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { request ->
                    val after = request.url.parameters["after"]?.toLongOrNull() ?: 0
                    asks.add(after)
                    val body =
                        when (after) {
                            // next_cursor claims 5 although only seq 2 carried text (3 and 4 were skipped rows).
                            0L -> {
                                """{"events":[{"seq":2,"type":"user","text":"one","timestamp":"t2"}],""" +
                                    """"next_cursor":5}"""
                            }

                            2L -> {
                                """{"events":[{"seq":5,"type":"reply","text":"two","timestamp":"t5"}],""" +
                                    """"next_cursor":5}"""
                            }

                            else -> {
                                """{"events":[],"next_cursor":$after}"""
                            }
                        }
                    respond(content = body, status = HttpStatusCode.OK, headers = jsonHeaders())
                }
            val repository = seededRepository(configuredSettings(), handler)

            assertTrue(repository.sync())
            assertEquals(listOf(0L, 2L, 5L), asks)
            assertEquals(5L, dao.cursor())
            assertEquals(listOf("one", "two"), dao.messages().first().map { it.text })
        }

    @Test
    fun `a malformed 2xx response is a malformed outcome, not a network outage`() =
        runBlocking {
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { respond(content = "not json", status = HttpStatusCode.OK, headers = jsonHeaders()) }
            val repository = seededRepository(configuredSettings(), handler)
            val key = repository.send("schema drift")!!

            assertEquals(ThreadRepository.ProcessResult.PERMANENT, repository.processPendingTurn(key))
            assertEquals(PendingStatus.FAILED, dao.pendingTurn(key)?.status)
        }
}
