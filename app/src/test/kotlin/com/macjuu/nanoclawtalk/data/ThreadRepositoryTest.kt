package com.macjuu.nanoclawtalk.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.macjuu.nanoclawtalk.settings.ConnectionMode
import com.macjuu.nanoclawtalk.settings.SettingsRepository
import com.macjuu.nanoclawtalk.settings.testSettingsRepository
import com.macjuu.nanoclawtalk.ui.isWorking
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
    private lateinit var attachments: AttachmentFiles

    /** Copies the capture bytes to the destination (the real compressor re-encodes a JPEG). */
    private class CopyingCompressor : PhotoCompressor {
        override suspend fun compress(
            source: File,
            dest: File,
        ): Boolean {
            dest.parentFile?.mkdirs()
            return runCatching { source.copyTo(dest, overwrite = true) }.isSuccess && dest.length() > 0
        }
    }

    private val compressor = CopyingCompressor()

    private class RecordingScheduler : SendScheduler {
        data class Call(
            val key: String,
            val replace: Boolean,
        )

        val calls = mutableListOf<Call>()
        val keys: List<String> get() = calls.map { it.key }
        val cancelled = mutableListOf<String>()

        override fun enqueue(
            idempotencyKey: String,
            replace: Boolean,
        ) {
            calls.add(Call(idempotencyKey, replace))
        }

        override fun cancel(idempotencyKey: String) {
            cancelled.add(idempotencyKey)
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
        attachments = AttachmentFiles(File(tempFolder.root, "images"), File(tempFolder.root, "cache"))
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
                install(ContentNegotiation) { json(MobileApi.json) }
            }
        return ThreadRepository(MobileApi(client), settings, dao, scheduler, compressor, attachments)
    }

    /** A fake host: accepts every submit, answers events from the given script, one script entry per page. */
    private fun scriptedHost(
        pages: List<String>,
        onRequest: (HttpRequestData, String) -> Unit = { _, _ -> },
    ): suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
        { request ->
            val path = request.url.encodedPath
            if (path.endsWith("/webhook/mobile/sessions")) {
                respond(
                    content = """{"sessions":[]}""",
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders(),
                )
            } else if (path.endsWith("/webhook/mobile/messages")) {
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
        settings.save("https://host.example.ts.net/nanoclaw", "test-token", "", ConnectionMode.TAILSCALE)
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
            val repository = ThreadRepository(MobileApi(client), settings, dao, scheduler, compressor, attachments)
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
    fun `an echo behind the cursor is found by a replay and clears the pending turn`() =
        runBlocking {
            // A host can hand out an echo seq below the cursor the app already holds (the
            // reply rendered, the incremental events?after=<cursor> read can never see the
            // user row). A full replay from 0 finds the echo by its client_key.
            val cursor = 55L
            var key = ""
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { request ->
                    val after = request.url.parameters["after"]?.toLongOrNull() ?: 0L
                    val page =
                        if (after == 0L) {
                            """{"events":[
                                {"seq":50,"type":"user","text":"hi","timestamp":"t50","client_key":"$key"},
                                {"seq":55,"type":"reply","text":"Evening.","timestamp":"t55"}
                            ],"next_cursor":55}"""
                        } else {
                            """{"events":[],"next_cursor":$after}"""
                        }
                    respond(
                        content = page,
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders(),
                    )
                }
            val repository = seededRepository(configuredSettings(), handler)
            key = repository.send("hi")!!
            dao.updatePendingTurn(key, PendingStatus.SUBMITTED, "mobile-1", null)
            dao.setCursor(SyncStateEntity(cursor = cursor))

            assertTrue(repository.sync())

            assertNull(dao.pendingTurn(key))
            assertEquals(cursor, dao.cursor())
            val items = repository.items.first()
            assertEquals(listOf("hi", "Evening."), items.map { it.text })
            assertTrue(items.all { it.pending == null })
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
            // The outbox is not a failure: the bubble reads as queued, and it keeps working.
            assertEquals(
                PendingVisual.QUEUED,
                repository.items
                    .first()
                    .single()
                    .pending,
            )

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
                    if (request.url.encodedPath.endsWith("/sessions")) {
                        respond(content = """{"sessions":[]}""", status = HttpStatusCode.OK, headers = jsonHeaders())
                    } else {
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
                    if (request.url.encodedPath.endsWith("/sessions")) {
                        respond(content = """{"sessions":[]}""", status = HttpStatusCode.OK, headers = jsonHeaders())
                    } else {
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

    @Test
    fun `a reaction queues a hidden turn with readable text and shows the badge optimistically`() =
        runBlocking {
            val repository = seededRepository(configuredSettings(), scriptedHost(emptyList()))
            dao.upsertMessages(listOf(MessageEntity(3, "reply", "Two things: the build is green.", "t3")))

            val key = repository.react(3, Reactions.GOOD_BOT)!!

            val turn = dao.pendingTurn(key)!!
            assertEquals(Reactions.GOOD_BOT, turn.reactionEmoji)
            assertEquals(3L, turn.reactionTargetSeq)
            assertEquals(
                "Reacted 👍 (good bot) to your message #3: \"Two things: the build is green.\"",
                turn.text,
            )
            assertEquals(PendingStatus.QUEUED, turn.status)
            assertEquals(listOf(key), scheduler.keys)
            val item = repository.items.first().single()
            assertEquals(Sender.REPLY, item.sender)
            assertEquals(Reactions.GOOD_BOT, item.reaction)
            assertEquals(PendingVisual.SENDING, item.reactionPending)
        }

    @Test
    fun `a reaction turn sends the structured reaction on the wire and an ordinary message omits it`() =
        runBlocking {
            val bodies = mutableListOf<String>()
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { request ->
                    if (request.url.encodedPath.endsWith("/messages")) {
                        bodies.add(bodyText(request.body))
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
            dao.upsertMessages(listOf(MessageEntity(3, "reply", "hi", "t3")))

            val textKey = repository.send("plain message")!!
            repository.processPendingTurn(textKey)
            val reactKey = repository.react(3, Reactions.CONFIRMED)!!
            repository.processPendingTurn(reactKey)

            assertEquals(2, bodies.size)
            assertFalse(bodies[0].contains("reaction"))
            assertTrue(bodies[1].contains("\"reaction\":{\"emoji\":\"✅\",\"target_seq\":3}"))
            assertEquals(PendingStatus.SUBMITTED, dao.pendingTurn(reactKey)?.status)
        }

    @Test
    fun `a synced reaction event becomes a badge on its target and never a bubble`() =
        runBlocking {
            val page =
                """{"events":[
                    {"seq":2,"type":"user","text":"hello","timestamp":"t2"},
                    {"seq":3,"type":"reply","text":"hi back","timestamp":"t3"},
                    {"seq":4,"type":"user","text":"Reacted 👍 (good bot) to your message #3: \"hi back\"",
                     "timestamp":"t4","reaction":{"emoji":"👍","target_seq":3}}
                ],"next_cursor":4}"""
            val repository = seededRepository(configuredSettings(), scriptedHost(listOf(page)))

            assertTrue(repository.sync())

            val items = repository.items.first()
            assertEquals(listOf(Sender.USER, Sender.REPLY), items.map { it.sender })
            assertEquals(listOf("hello", "hi back"), items.map { it.text })
            assertEquals("👍", items[1].reaction)
            assertNull(items[1].reactionPending)
            assertTrue(items[1].awaitingReply)
            assertEquals(4L, dao.cursor())
            // Tapping the emoji already on the reply queues nothing.
            assertNull(repository.react(3, Reactions.GOOD_BOT))
        }

    @Test
    fun `an echoed reaction with a disallowed emoji degrades to a plain message`() =
        runBlocking {
            val page =
                """{"events":[
                    {"seq":3,"type":"reply","text":"hi back","timestamp":"t3"},
                    {"seq":4,"type":"user","text":"not a fixed reaction","timestamp":"t4",
                     "reaction":{"emoji":"🔥","target_seq":3}}
                ],"next_cursor":4}"""
            val repository = seededRepository(configuredSettings(), scriptedHost(listOf(page)))

            assertTrue(repository.sync())

            val items = repository.items.first()
            assertEquals(listOf(Sender.REPLY, Sender.USER), items.map { it.sender })
            assertEquals("not a fixed reaction", items[1].text)
            assertNull(items[0].reaction)
        }

    @Test
    fun `a reaction to an older reply badges it without marking the newest reply as awaiting`() =
        runBlocking {
            val page =
                """{"events":[
                    {"seq":3,"type":"reply","text":"first reply","timestamp":"t3"},
                    {"seq":5,"type":"reply","text":"second reply","timestamp":"t5"},
                    {"seq":6,"type":"user","text":"Reacted ✅","timestamp":"t6",
                     "reaction":{"emoji":"✅","target_seq":3}}
                ],"next_cursor":6}"""
            val repository = seededRepository(configuredSettings(), scriptedHost(listOf(page)))

            assertTrue(repository.sync())

            val items = repository.items.first()
            assertEquals(listOf(3L, 5L), items.map { it.seq })
            assertEquals("✅", items[0].reaction)
            assertNull(items[1].reaction)
            assertFalse(items[0].awaitingReply)
            assertFalse(items[1].awaitingReply)
        }

    @Test
    fun `a newer reaction replaces the earlier badge`() =
        runBlocking {
            val page =
                """{"events":[
                    {"seq":3,"type":"reply","text":"hi back","timestamp":"t3"},
                    {"seq":4,"type":"user","text":"Reacted 👍","timestamp":"t4",
                     "reaction":{"emoji":"👍","target_seq":3}},
                    {"seq":5,"type":"user","text":"Reacted ✅","timestamp":"t5",
                     "reaction":{"emoji":"✅","target_seq":3}}
                ],"next_cursor":5}"""
            val repository = seededRepository(configuredSettings(), scriptedHost(listOf(page)))

            assertTrue(repository.sync())

            val item = repository.items.first().single()
            assertEquals("✅", item.reaction)
        }

    @Test
    fun `the reaction echo clears the pending turn and settles the optimistic badge`() =
        runBlocking {
            val repository = seededRepository(configuredSettings(), scriptedHost(emptyList()))
            dao.upsertMessages(listOf(MessageEntity(3, "reply", "hi back", "t3")))
            val key = repository.react(3, Reactions.CONFIRMED)!!

            val page =
                """{"events":[
                    {"seq":4,"type":"user","text":"Reacted ✅","timestamp":"t4","client_key":"$key",
                     "reaction":{"emoji":"✅","target_seq":3}},
                    {"seq":5,"type":"reply","text":"Anytime.","timestamp":"t5"}
                ],"next_cursor":5}"""
            val echoing = seededRepository(configuredSettings(), scriptedHost(listOf(page)))

            assertTrue(echoing.sync())

            assertNull(dao.pendingTurn(key))
            val items = echoing.items.first()
            assertEquals(listOf(Sender.REPLY, Sender.REPLY), items.map { it.sender })
            val target = items.first { it.seq == 3L }
            assertEquals(Reactions.CONFIRMED, target.reaction)
            assertNull(target.reactionPending)
            assertFalse(target.awaitingReply)
        }

    @Test
    fun `a changed pick replaces a queued turn with a new key and repeats are no-ops`() =
        runBlocking {
            val repository = seededRepository(configuredSettings(), scriptedHost(emptyList()))
            dao.upsertMessages(listOf(MessageEntity(3, "reply", "hi", "t3")))

            val first = repository.react(3, Reactions.GOOD_BOT)!!
            val second = repository.react(3, Reactions.BAD_BOT)!!

            // A different pick while the first is still queued gets its own key; the queued
            // turn is replaced rather than left alongside (WorkManager KEEP would not
            // restart the worker for the same key).
            assertTrue(second != first)
            assertNull(dao.pendingTurn(first))
            assertEquals(listOf(first), scheduler.cancelled)
            assertEquals(Reactions.BAD_BOT, dao.pendingTurn(second)?.reactionEmoji)
            assertEquals(1, dao.pendingTurnsOnce().size)
            assertEquals(2, scheduler.keys.size)
            assertEquals(
                Reactions.BAD_BOT,
                repository.items
                    .first()
                    .single()
                    .reaction,
            )

            // Same emoji while that turn is queued: no second turn.
            assertNull(repository.react(3, Reactions.BAD_BOT))
            assertEquals(2, scheduler.keys.size)

            // Same emoji while it is submitted (echo not yet synced): still a no-op.
            dao.updatePendingTurn(second, PendingStatus.SUBMITTED, "job-1", null)
            assertNull(repository.react(3, Reactions.BAD_BOT))
            // A different pick after submit needs a new turn (the first is already on the host).
            val third = repository.react(3, Reactions.GOOD_BOT)!!
            assertTrue(third != second)
            assertEquals(2, dao.pendingTurnsOnce().size)
        }

    @Test
    fun `invalid reactions and non-reply targets are rejected before queueing`() =
        runBlocking {
            val repository = seededRepository(configuredSettings(), scriptedHost(emptyList()))
            dao.upsertMessages(
                listOf(
                    MessageEntity(2, "user", "hello", "t2"),
                    MessageEntity(3, "reply", "hi", "t3"),
                ),
            )

            assertNull(repository.react(3, "🔥"))
            assertNull(repository.react(2, Reactions.GOOD_BOT))
            assertNull(repository.react(99, Reactions.GOOD_BOT))
            assertTrue(dao.pendingTurnsOnce().isEmpty())
            assertTrue(scheduler.keys.isEmpty())
        }

    @Test
    fun `a failed reaction shows as failed on its badge and retryFailed requeues it`() =
        runBlocking {
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { respond(content = "", status = HttpStatusCode.BadRequest) }
            val repository = seededRepository(configuredSettings(), handler)
            dao.upsertMessages(listOf(MessageEntity(3, "reply", "hi", "t3")))
            val key = repository.react(3, Reactions.CONFUSED)!!

            assertEquals(ThreadRepository.ProcessResult.PERMANENT, repository.processPendingTurn(key))
            val item = repository.items.first().single()
            assertEquals(Reactions.CONFUSED, item.reaction)
            assertEquals(PendingVisual.FAILED, item.reactionPending)

            // Tapping the same emoji again re-queues the failed turn under the same key.
            assertEquals(key, repository.react(3, Reactions.CONFUSED))
            assertEquals(PendingStatus.QUEUED, dao.pendingTurn(key)?.status)

            dao.updatePendingTurn(key, PendingStatus.FAILED, null, "http 400")
            repository.retryFailed()
            assertEquals(PendingStatus.QUEUED, dao.pendingTurn(key)?.status)
        }

    @Test
    fun `a photo turn stores a compressed copy, shows it optimistically, and sends the attachment`() =
        runBlocking {
            val bodies = mutableListOf<String>()
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { request ->
                    if (request.url.encodedPath.endsWith("/messages")) {
                        bodies.add(bodyText(request.body))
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
            val source = File(tempFolder.root, "capture.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }

            val key = repository.sendImage(source.absolutePath, "  what is this?  ")!!

            val turn = dao.pendingTurn(key)!!
            assertEquals("what is this?", turn.text)
            assertEquals("image/jpeg", turn.imageMime)
            assertTrue(turn.imageName!!.startsWith("photo-"))
            assertTrue(File(turn.imagePath!!).isFile)
            val item = repository.items.first().single()
            assertEquals(Sender.USER, item.sender)
            assertEquals(ChatImage.Local(turn.imagePath!!), item.image)
            assertEquals(PendingVisual.SENDING, item.pending)

            assertEquals(ThreadRepository.ProcessResult.DONE, repository.processPendingTurn(key))
            assertEquals(1, bodies.size)
            assertTrue(
                bodies[0].contains(
                    "\"attachments\":[{\"name\":\"${turn.imageName}\",\"mimeType\":\"image/jpeg\"," +
                        "\"size\":4,\"data\":\"AQIDBA==\"}]",
                ),
            )
            assertTrue(bodies[0].contains("\"text\":\"what is this?\""))
        }

    @Test
    fun `a caption-less photo sends an empty text with the attachment`() =
        runBlocking {
            val bodies = mutableListOf<String>()
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { request ->
                    if (request.url.encodedPath.endsWith("/messages")) {
                        bodies.add(bodyText(request.body))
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
            val source = File(tempFolder.root, "capture.jpg").apply { writeBytes(byteArrayOf(9)) }

            val key = repository.sendImage(source.absolutePath, "   ")!!

            assertEquals("", dao.pendingTurn(key)!!.text)
            assertEquals(ThreadRepository.ProcessResult.DONE, repository.processPendingTurn(key))
            assertTrue(bodies[0].contains("\"text\":\"\""))
            assertTrue(bodies[0].contains("\"attachments\":[{"))
        }

    @Test
    fun `a photo turn whose image file is missing fails permanently`() =
        runBlocking {
            val repository = seededRepository(configuredSettings(), scriptedHost(emptyList()))
            dao.upsertPendingTurn(
                PendingTurnEntity(
                    idempotencyKey = "img-1",
                    text = "caption",
                    createdAt = "t1",
                    status = PendingStatus.QUEUED,
                    imagePath = File(tempFolder.root, "gone.jpg").absolutePath,
                    imageName = "photo-gone.jpg",
                    imageMime = "image/jpeg",
                ),
            )

            assertEquals(ThreadRepository.ProcessResult.PERMANENT, repository.processPendingTurn("img-1"))
            assertEquals(PendingStatus.FAILED, dao.pendingTurn("img-1")?.status)
            assertEquals(
                PendingVisual.FAILED,
                repository.items
                    .first()
                    .single()
                    .pending,
            )
        }

    @Test
    fun `a photo that cannot be compressed is not queued`() =
        runBlocking {
            val failing =
                object : PhotoCompressor {
                    override suspend fun compress(
                        source: File,
                        dest: File,
                    ): Boolean = false
                }
            val client =
                HttpClient(MockEngine { respond(content = "", status = HttpStatusCode.OK) }) {
                    expectSuccess = false
                    install(ContentNegotiation) { json(MobileApi.json) }
                }
            val repository =
                ThreadRepository(MobileApi(client), configuredSettings(), dao, scheduler, failing, attachments)
            val source = File(tempFolder.root, "capture.jpg").apply { writeBytes(byteArrayOf(1)) }

            assertNull(repository.sendImage(source.absolutePath, "caption"))
            assertTrue(dao.pendingTurnsOnce().isEmpty())
            assertTrue(scheduler.keys.isEmpty())
        }

    @Test
    fun `a synced image event becomes a remote image bubble with empty text allowed`() =
        runBlocking {
            val page =
                """{"events":[
                    {"seq":2,"type":"user","text":"","timestamp":"t2","attachments":[{"name":"photo-1.jpg","mimeType":"image/jpeg"}]},
                    {"seq":3,"type":"reply","text":"That is a cat.","timestamp":"t3"}
                ],"next_cursor":3}"""
            val repository = seededRepository(configuredSettings(), scriptedHost(listOf(page)))

            assertTrue(repository.sync())

            val items = repository.items.first()
            assertEquals(listOf(Sender.USER, Sender.REPLY), items.map { it.sender })
            assertEquals("", items[0].text)
            assertEquals(ChatImage.Remote(2, "photo-1.jpg", "image/jpeg"), items[0].image)
            assertNull(items[1].image)
            assertEquals(3L, dao.cursor())
        }

    @Test
    fun `resolveImage downloads a host attachment once and caches it`() =
        runBlocking {
            val imageBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
            var fetches = 0
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { request ->
                    if (request.url.encodedPath.endsWith("/attachments")) {
                        fetches += 1
                        assertEquals("4", request.url.parameters["seq"])
                        assertEquals("photo-9.jpg", request.url.parameters["name"])
                        assertEquals("Bearer test-token", request.headers[HttpHeaders.Authorization])
                        respond(
                            content = imageBytes,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "image/jpeg"),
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
            val image = ChatImage.Remote(4, "photo-9.jpg", "image/jpeg")

            val first = repository.resolveImage(image)!!
            assertEquals(imageBytes.toList(), first.readBytes().toList())
            val second = repository.resolveImage(image)!!
            assertEquals(first.absolutePath, second.absolutePath)
            assertEquals(1, fetches)
        }

    @Test
    fun `resolveImage prefers the sent copy and skips the download for own uploads`() =
        runBlocking {
            var fetches = 0
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { _ ->
                    fetches += 1
                    respond(content = "", status = HttpStatusCode.InternalServerError)
                }
            val repository = seededRepository(configuredSettings(), handler)
            val sent =
                attachments.sentFile("photo-own.jpg").apply {
                    parentFile?.mkdirs()
                    writeBytes(byteArrayOf(7, 7))
                }

            val resolved = repository.resolveImage(ChatImage.Remote(5, "photo-own.jpg", "image/jpeg"))

            assertEquals(sent.absolutePath, resolved?.absolutePath)
            assertEquals(0, fetches)
        }

    @Test
    fun `resolveImage returns null when the host rejects the download`() =
        runBlocking {
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { respond(content = "", status = HttpStatusCode.Unauthorized) }
            val repository = seededRepository(configuredSettings(), handler)

            assertNull(repository.resolveImage(ChatImage.Remote(4, "photo-9.jpg", "image/jpeg")))
            assertNull(repository.resolveImage(ChatImage.Local(File(tempFolder.root, "missing.jpg").absolutePath)))
        }

    @Test
    fun `a path-like attachment name is rejected before any file access or download`() =
        runBlocking {
            var fetches = 0
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { _ ->
                    fetches += 1
                    respond(content = "", status = HttpStatusCode.InternalServerError)
                }
            val repository = seededRepository(configuredSettings(), handler)
            val outside = File(tempFolder.root, "secret.jpg").apply { writeBytes(byteArrayOf(1)) }

            assertNull(repository.resolveImage(ChatImage.Remote(4, "../secret.jpg", "image/jpeg")))
            assertNull(repository.resolveImage(ChatImage.Remote(4, outside.absolutePath, "image/jpeg")))
            assertNull(repository.resolveImage(ChatImage.Remote(4, "..", "image/jpeg")))
            assertEquals(0, fetches)
        }

    @Test
    fun `a failed compression leaves no partial file in the sent dir`() =
        runBlocking {
            val partial =
                object : PhotoCompressor {
                    override suspend fun compress(
                        source: File,
                        dest: File,
                    ): Boolean {
                        dest.parentFile?.mkdirs()
                        dest.writeBytes(byteArrayOf(1, 2, 3))
                        return false
                    }
                }
            val client =
                HttpClient(MockEngine { respond(content = "", status = HttpStatusCode.OK) }) {
                    expectSuccess = false
                    install(ContentNegotiation) { json(MobileApi.json) }
                }
            val repository =
                ThreadRepository(MobileApi(client), configuredSettings(), dao, scheduler, partial, attachments)
            val source = File(tempFolder.root, "capture.jpg").apply { writeBytes(byteArrayOf(1)) }

            assertNull(repository.sendImage(source.absolutePath, "caption"))
            val leftovers: List<String> = attachments.sentDir.listFiles()?.map { it.name } ?: emptyList()
            assertEquals(emptyList<String>(), leftovers)
            assertTrue(dao.pendingTurnsOnce().isEmpty())
        }

    @Test
    fun `retryFailed skips a photo turn whose image file is missing`() =
        runBlocking {
            val repository = seededRepository(configuredSettings(), scriptedHost(emptyList()))
            dao.upsertPendingTurn(
                PendingTurnEntity(
                    idempotencyKey = "img-gone",
                    text = "caption",
                    createdAt = "t1",
                    status = PendingStatus.QUEUED,
                    imagePath = File(tempFolder.root, "gone.jpg").absolutePath,
                    imageName = "photo-gone.jpg",
                    imageMime = "image/jpeg",
                ),
            )
            assertEquals(ThreadRepository.ProcessResult.PERMANENT, repository.processPendingTurn("img-gone"))
            val scheduled = scheduler.keys.size

            repository.retryFailed()

            assertEquals(PendingStatus.FAILED, dao.pendingTurn("img-gone")?.status)
            assertEquals(scheduled, scheduler.keys.size)
        }

    @Test
    fun `invalidateImage drops a cache file so the next resolve downloads again`() =
        runBlocking {
            var fetches = 0
            val imageBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { request ->
                    if (request.url.encodedPath.endsWith("/attachments")) {
                        fetches += 1
                        respond(
                            content = imageBytes,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "image/jpeg"),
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
            val image = ChatImage.Remote(4, "photo-9.jpg", "image/jpeg")

            assertTrue(repository.resolveImage(image)!!.isFile)
            repository.invalidateImage(image)
            assertTrue(repository.resolveImage(image)!!.isFile)
            assertEquals(2, fetches)
        }

    @Test
    fun `an attachment on a reply event is ignored`() =
        runBlocking {
            val page =
                """{"events":[
                    {"seq":3,"type":"reply","text":"hi","timestamp":"t3",
                     "attachments":[{"name":"photo-1.jpg","mimeType":"image/jpeg"}]}
                ],"next_cursor":3}"""
            val repository = seededRepository(configuredSettings(), scriptedHost(listOf(page)))

            assertTrue(repository.sync())

            val item = repository.items.first().single()
            assertEquals(Sender.REPLY, item.sender)
            assertNull(item.image)
        }

    @Test
    fun `sync maps a permanent 4xx to setup rather than unreachable`() =
        runBlocking {
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { respond(content = "", status = HttpStatusCode.NotFound) }
            val repository = seededRepository(configuredSettings(), handler)

            assertFalse(repository.sync())
            assertEquals(SyncStatus.NeedsSetup, repository.syncStatus.value)
        }

    @Test
    fun `resolveImage rejects bytes that are not an image or exceed the size cap`() =
        runBlocking {
            var body = byteArrayOf(1, 2, 3, 4)
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { request ->
                    if (request.url.encodedPath.endsWith("/attachments")) {
                        respond(
                            content = body,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "image/jpeg"),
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
            val image = ChatImage.Remote(4, "photo-9.jpg", "image/jpeg")

            assertNull(repository.resolveImage(image))

            body =
                ByteArray(ThreadRepository.MAX_IMAGE_BYTES + 1).also {
                    it[0] = 0xFF.toByte()
                    it[1] = 0xD8.toByte()
                    it[2] = 0xFF.toByte()
                }
            assertNull(repository.resolveImage(image))
            assertFalse(attachments.cacheFile(4, "photo-9.jpg")!!.exists())
        }

    private val questionPage =
        """{"events":[
            {"seq":2,"type":"user","text":"hello","timestamp":"t2"},
            {"seq":3,"type":"question","text":"Which repo should I look at?","timestamp":"t3",
             "question_id":"msg-1","title":"Pick a repo",
             "options":[{"label":"Talk","value":"talk-1"},{"label":"Other","value":"other-2"}]}
        ],"next_cursor":3}"""

    /** A host that accepts the answer (202) and returns the events page; records the answer body. */
    private fun answeringHost(
        answers: MutableList<String>,
        status: HttpStatusCode = HttpStatusCode.Accepted,
    ): suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
        { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/answer") -> {
                    answers.add(bodyText(request.body))
                    respond(
                        content = if (status == HttpStatusCode.Accepted) """{"ok":true}""" else "",
                        status = status,
                        headers = jsonHeaders(),
                    )
                }

                path.endsWith("/events") -> {
                    val after = request.url.parameters["after"]?.toLongOrNull() ?: 0
                    respond(
                        content = if (after == 0L) questionPage else """{"events":[],"next_cursor":$after}""",
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders(),
                    )
                }

                else -> {
                    respond(content = "", status = HttpStatusCode.NotFound)
                }
            }
        }

    @Test
    fun `a question event is cached as a card with its options and never as a bubble`() =
        runBlocking {
            val repository = seededRepository(configuredSettings(), answeringHost(mutableListOf()))

            assertTrue(repository.sync())

            val items = repository.items.first()
            assertEquals(2, items.size)
            assertEquals(Sender.USER, items[0].sender)
            val question = items[1].question!!
            assertEquals("msg-1", question.questionId)
            assertEquals("Pick a repo", question.title)
            assertEquals("Which repo should I look at?", question.text)
            assertEquals(listOf("Talk", "Other"), question.options.map { it.label })
            assertEquals(listOf("talk-1", "other-2"), question.options.map { it.value })
            assertNull(question.answeredValue)
            assertNull(question.answerState)
            // A question means the agent is waiting on us, not that a reply is still coming.
            assertFalse(isWorking(items))
        }

    @Test
    fun `a question event without usable options is skipped, leaving the cursor advanced`() =
        runBlocking {
            val page =
                """{"events":[
                    {"seq":3,"type":"question","text":"Which?","timestamp":"t3","question_id":"msg-1",
                     "title":"Pick","options":[]},
                    {"seq":4,"type":"reply","text":"hi back","timestamp":"t4"}
                ],"next_cursor":4}"""
            val repository = seededRepository(configuredSettings(), scriptedHost(listOf(page)))

            assertTrue(repository.sync())

            val items = repository.items.first()
            assertEquals(listOf("hi back"), items.map { it.text })
            assertNull(items.single().question)
            assertEquals(4L, dao.cursor())
        }

    @Test
    fun `answering a question posts the option value and marks the card sent`() =
        runBlocking {
            val answers = mutableListOf<String>()
            val repository = seededRepository(configuredSettings(), answeringHost(answers))
            repository.sync()

            assertTrue(repository.answer("msg-1", "talk-1"))

            assertEquals(1, answers.size)
            assertEquals("""{"question_id":"msg-1","value":"talk-1"}""", answers.single())
            val question = repository.items.first()[1].question!!
            assertEquals("talk-1", question.answeredValue)
            assertEquals(AnswerState.SENT, question.answerState)
            assertEquals("talk-1", dao.latestQuestion()?.answeredValue)
            // Answered: no longer offered by the notification path.
            assertNull(repository.openQuestion())
        }

    @Test
    fun `a rejected answer leaves the card failed so it can be tapped again`() =
        runBlocking {
            val answers = mutableListOf<String>()
            val repository =
                seededRepository(configuredSettings(), answeringHost(answers, HttpStatusCode.NotFound))
            repository.sync()

            assertFalse(repository.answer("msg-1", "talk-1"))

            val question =
                repository.items
                    .first()
                    .last()
                    .question!!
            assertEquals("talk-1", question.answeredValue)
            assertEquals(AnswerState.FAILED, question.answerState)
        }

    @Test
    fun `a question with no credentials fails without calling the host`() =
        runBlocking {
            val answers = mutableListOf<String>()
            val repository = seededRepository(settingsRepository(), answeringHost(answers))

            assertFalse(repository.answer("msg-1", "talk-1"))

            assertTrue(answers.isEmpty())
            assertEquals(SyncStatus.NeedsSetup, repository.syncStatus.value)
        }

    @Test
    fun `openQuestion offers the newest unanswered question only while it is still live`() =
        runBlocking {
            val repository = seededRepository(configuredSettings(), answeringHost(mutableListOf()))
            repository.sync()

            val open = repository.openQuestion()!!
            assertEquals("msg-1", open.questionId)
            assertEquals(2, open.options.size)

            // A reply after the question means the agent moved on (timeout, or answered elsewhere).
            dao.upsertMessages(
                listOf(MessageEntity(seq = 4, type = "reply", text = "never mind", timestamp = "t4")),
            )
            assertNull(repository.openQuestion())
        }

    @Test
    fun `answering twice posts once and the second tap is a no-op`() =
        runBlocking {
            val answers = mutableListOf<String>()
            val repository = seededRepository(configuredSettings(), answeringHost(answers))
            repository.sync()

            assertTrue(repository.answer("msg-1", "talk-1"))
            assertTrue(repository.answer("msg-1", "talk-1"))

            assertEquals(1, answers.size)
            assertEquals(
                AnswerState.SENT,
                repository.items
                    .first()[1]
                    .question
                    ?.answerState,
            )
        }

    @Test
    fun `answerIfOpen drops a stale notification tap without a request`() =
        runBlocking {
            val answers = mutableListOf<String>()
            val repository = seededRepository(configuredSettings(), answeringHost(answers))
            repository.sync()

            // The agent moved on: the notification's buttons must not resolve anything now.
            dao.upsertMessages(
                listOf(MessageEntity(seq = 4, type = "reply", text = "never mind", timestamp = "t4")),
            )
            assertFalse(repository.answerIfOpen("msg-1", "talk-1"))
            assertTrue(answers.isEmpty())
        }

    @Test
    fun `answerIfOpen refuses a value that is not one of the question's options`() =
        runBlocking {
            val answers = mutableListOf<String>()
            val repository = seededRepository(configuredSettings(), answeringHost(answers))
            repository.sync()

            assertFalse(repository.answerIfOpen("msg-1", "not-an-option"))
            assertTrue(answers.isEmpty())
            assertEquals("msg-1", repository.openQuestion()?.questionId)
        }

    @Test
    fun `a status event ends a waiting turn on a stopped notice`() =
        runBlocking {
            val page =
                """{"events":[
                    {"seq":2,"type":"user","text":"hello","timestamp":"t2"},
                    {"seq":3,"type":"status","state":"cancelled","timestamp":"t3"}
                ],"next_cursor":3}"""
            val repository = seededRepository(configuredSettings(), scriptedHost(listOf(page)))

            assertTrue(repository.sync())

            val items = repository.items.first()
            assertEquals(2, items.size)
            assertEquals("cancelled", items[1].notice)
            assertEquals("", items[1].text)
            assertFalse(isWorking(items))
        }

    @Test
    fun `cancel asks the host to stop the turn and syncs the stopped notice`() =
        runBlocking {
            var cancelCalls = 0
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { request ->
                    when {
                        request.url.encodedPath.endsWith("/cancel") -> {
                            cancelCalls += 1
                            respond(
                                content = """{"cancelled":true}""",
                                status = HttpStatusCode.Accepted,
                                headers = jsonHeaders(),
                            )
                        }

                        request.url.encodedPath.endsWith("/events") -> {
                            val after = request.url.parameters["after"]?.toLongOrNull() ?: 0
                            val body =
                                when {
                                    after == 0L -> {
                                        """{"events":[{"seq":2,"type":"user","text":"hello","timestamp":"t2"}],"next_cursor":2}"""
                                    }

                                    // The status page exists only once the host was asked to cancel.
                                    after == 2L && cancelCalls > 0 -> {
                                        """{"events":[{"seq":3,"type":"status","state":"cancelled","timestamp":"t3"}],"next_cursor":3}"""
                                    }

                                    else -> {
                                        """{"events":[],"next_cursor":$after}"""
                                    }
                                }
                            respond(content = body, status = HttpStatusCode.OK, headers = jsonHeaders())
                        }

                        else -> {
                            respond(content = "", status = HttpStatusCode.NotFound)
                        }
                    }
                }
            val repository = seededRepository(configuredSettings(), handler)
            repository.sync()
            assertTrue(isWorking(repository.items.first()))

            assertTrue(repository.cancel())

            assertEquals(1, cancelCalls)
            assertFalse(isWorking(repository.items.first()))
            assertEquals(
                "cancelled",
                repository.items
                    .first()
                    .last()
                    .notice,
            )
        }

    @Test
    fun `cancel reports false when the host had nothing running`() =
        runBlocking {
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { request ->
                    if (request.url.encodedPath.endsWith("/cancel")) {
                        respond(
                            content = """{"cancelled":false}""",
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

            assertFalse(repository.cancel())
        }

    @Test
    fun `refreshHostState loads the read-only state and keeps the last one when unreachable`() =
        runBlocking {
            var fail = false
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { request ->
                    assertTrue(request.url.encodedPath.endsWith("/webhook/mobile/state"))
                    if (fail) {
                        respond(content = """{"error":"boom"}""", status = HttpStatusCode.InternalServerError)
                    } else {
                        respond(
                            content =
                                """{"session_id":"sess-1","agent":"Marvin","provider":"anthropic",""" +
                                    """"model":"claude-sonnet-4-5-20250929","context_tokens":24000,""" +
                                    """"context_max":200000,"context_percent":12,"container":"idle",""" +
                                    """"last_active":"2026-12-31T09:58:00.000Z"}""",
                            status = HttpStatusCode.OK,
                            headers = jsonHeaders(),
                        )
                    }
                }
            val repository = seededRepository(configuredSettings(), handler)
            assertNull(repository.hostState.value)

            repository.refreshHostState()
            val state = repository.hostState.value!!
            assertEquals("Marvin", state.agent)
            assertEquals("claude-sonnet-4-5-20250929", state.model)
            assertEquals(12, state.contextPercent)
            assertEquals("2026-12-31T09:58:00.000Z", state.lastActive)

            // A failed refresh leaves the last known state in place.
            fail = true
            repository.refreshHostState()
            assertEquals(state, repository.hostState.value)
        }

    @Test
    fun `refreshSessions lists the host sessions and adopts cached rows onto the active one`() =
        runBlocking {
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { request ->
                    assertTrue(request.url.encodedPath.endsWith("/webhook/mobile/sessions"))
                    respond(
                        content =
                            """{"sessions":[""" +
                                """{"id":"sess-2","created_at":"2026-12-31T10:00:00Z","active":true},""" +
                                """{"id":"sess-1","created_at":"2026-12-27T09:00:00Z","active":false}]}""",
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders(),
                    )
                }
            val repository = seededRepository(configuredSettings(), handler)
            // Rows cached before any session id was known (a v4 database, an offline turn).
            dao.upsertMessages(listOf(MessageEntity(3, "reply", "hello there", "t3")))
            dao.setCursor(SyncStateEntity(cursor = 3))

            assertTrue(repository.refreshSessions())

            assertEquals(listOf("sess-2", "sess-1"), repository.sessions.value.map { it.id })
            assertEquals(
                "sess-2",
                repository.sessions.value
                    .first { it.active }
                    .id,
            )
            assertEquals("hello there", dao.message(3, "sess-2")?.text)
            assertNull(dao.message(3, ""))
            assertEquals(3L, dao.cursor("sess-2"))
            assertNull(dao.cursor(""))
            assertEquals(
                "hello there",
                repository.items
                    .first()
                    .single()
                    .text,
            )
        }

    @Test
    fun `a selected session syncs with its own cursor and the active one keeps its own`() =
        runBlocking {
            val requested = mutableListOf<Pair<String?, Long>>()
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { request ->
                    val path = request.url.encodedPath
                    when {
                        path.endsWith("/sessions") -> {
                            respond(
                                content =
                                    """{"sessions":[""" +
                                        """{"id":"sess-2","created_at":"2026-12-31T10:00:00Z","active":true},""" +
                                        """{"id":"sess-1","created_at":"2026-12-27T09:00:00Z","active":false}]}""",
                                status = HttpStatusCode.OK,
                                headers = jsonHeaders(),
                            )
                        }

                        path.endsWith("/events") -> {
                            val session = request.url.parameters["session"]
                            val after = request.url.parameters["after"]?.toLongOrNull() ?: 0L
                            requested.add(session to after)
                            val page =
                                if (session == "sess-1" && after == 0L) {
                                    """{"events":[
                                        {"seq":2,"type":"reply","text":"old thread","timestamp":"t2"}
                                    ],"next_cursor":2}"""
                                } else if (session == "sess-2" && after == 0L) {
                                    """{"events":[
                                        {"seq":4,"type":"reply","text":"live thread","timestamp":"t4"}
                                    ],"next_cursor":4}"""
                                } else {
                                    """{"events":[],"next_cursor":$after}"""
                                }
                            respond(content = page, status = HttpStatusCode.OK, headers = jsonHeaders())
                        }

                        else -> {
                            respond(
                                content = """{"events":[],"next_cursor":0}""",
                                status = HttpStatusCode.OK,
                                headers = jsonHeaders(),
                            )
                        }
                    }
                }
            val settings = configuredSettings()
            val repository = seededRepository(settings, handler)
            repository.refreshSessions()
            assertTrue(repository.sync())
            assertEquals(listOf("live thread"), repository.items.first().map { it.text })

            repository.selectSession("sess-1")
            assertEquals(listOf("old thread"), repository.items.first().map { it.text })
            assertEquals(2L, dao.cursor("sess-1"))
            assertEquals(4L, dao.cursor("sess-2"))
            assertTrue(requested.contains("sess-1" to 0L))
            assertTrue(requested.contains("sess-2" to 4L))

            // Back to the active session: its cache and cursor are still there.
            repository.selectSession(null)
            assertEquals(listOf("live thread"), repository.items.first().map { it.text })
            assertNull(settings.selectedSessionId.first())
        }

    @Test
    fun `a submit carries the active session id, and newSession follows the fresh one`() =
        runBlocking {
            val bodies = mutableListOf<String>()
            var created = false
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { request ->
                    val path = request.url.encodedPath
                    when {
                        path.endsWith("/messages") -> {
                            bodies.add(bodyText(request.body))
                            respond(
                                content = """{"job_id":"mobile-1","cursor":0}""",
                                status = HttpStatusCode.Accepted,
                                headers = jsonHeaders(),
                            )
                        }

                        path.endsWith("/sessions") && request.method.value == "POST" -> {
                            created = true
                            respond(
                                content =
                                    """{"session":{"id":"sess-2","created_at":"2026-12-31T10:00:00Z","active":true}}""",
                                status = HttpStatusCode.Created,
                                headers = jsonHeaders(),
                            )
                        }

                        path.endsWith("/sessions") -> {
                            val sessions =
                                if (created) {
                                    """{"id":"sess-2","created_at":"2026-12-31T10:00:00Z","active":true},""" +
                                        """{"id":"sess-1","created_at":"2026-12-27T09:00:00Z","active":false}"""
                                } else {
                                    """{"id":"sess-1","created_at":"2026-12-27T09:00:00Z","active":true}"""
                                }
                            respond(
                                content = """{"sessions":[$sessions]}""",
                                status = HttpStatusCode.OK,
                                headers = jsonHeaders(),
                            )
                        }

                        path.endsWith("/state") -> {
                            respond(
                                content = """{"session_id":"sess-2","agent":"Marvin"}""",
                                status = HttpStatusCode.OK,
                                headers = jsonHeaders(),
                            )
                        }

                        else -> {
                            respond(
                                content = """{"events":[],"next_cursor":0}""",
                                status = HttpStatusCode.OK,
                                headers = jsonHeaders(),
                            )
                        }
                    }
                }
            val settings = configuredSettings()
            val repository = seededRepository(settings, handler)
            repository.refreshSessions()
            val key = repository.send("hello live")!!
            assertEquals("sess-1", dao.pendingTurn(key)?.sessionId)
            assertEquals(ThreadRepository.ProcessResult.DONE, repository.processPendingTurn(key))
            assertTrue(bodies.single().contains("\"session_id\":\"sess-1\""))

            assertTrue(repository.newSession())
            assertEquals(
                "sess-2",
                repository.sessions.value
                    .first { it.active }
                    .id,
            )
            assertEquals(listOf("sess-2", "sess-1"), repository.sessions.value.map { it.id })
            assertNull(settings.selectedSessionId.first())
            val after = repository.send("on the new session")!!
            assertEquals("sess-2", dao.pendingTurn(after)?.sessionId)
        }

    @Test
    fun `a 409 submit marks the turn ended by its session and never retries it`() =
        runBlocking {
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { request ->
                    if (request.url.encodedPath.endsWith("/messages")) {
                        respond(
                            content = """{"error":"session closed"}""",
                            status = HttpStatusCode.Conflict,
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
            val key = repository.send("too late")!!

            assertEquals(ThreadRepository.ProcessResult.PERMANENT, repository.processPendingTurn(key))
            assertEquals(PendingStatus.FAILED, dao.pendingTurn(key)?.status)
            assertEquals(
                PendingVisual.ENDED,
                repository.items
                    .first()
                    .single()
                    .pending,
            )

            repository.retryFailed()
            assertEquals(PendingStatus.FAILED, dao.pendingTurn(key)?.status)
            assertTrue(scheduler.calls.none { it.replace })
        }

    @Test
    fun `an archived session is read-only for reactions and its dispatch goes to the active one`() =
        runBlocking {
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
                { request ->
                    when {
                        request.url.encodedPath.endsWith("/sessions") -> {
                            respond(
                                content =
                                    """{"sessions":[""" +
                                        """{"id":"sess-2","created_at":"2026-12-31T10:00:00Z","active":true},""" +
                                        """{"id":"sess-1","created_at":"2026-12-27T09:00:00Z","active":false}]}""",
                                status = HttpStatusCode.OK,
                                headers = jsonHeaders(),
                            )
                        }

                        else -> {
                            respond(
                                content = """{"events":[],"next_cursor":0}""",
                                status = HttpStatusCode.OK,
                                headers = jsonHeaders(),
                            )
                        }
                    }
                }
            val settings = configuredSettings()
            val repository = seededRepository(settings, handler)
            repository.refreshSessions()
            dao.upsertMessages(listOf(MessageEntity(3, "reply", "old reply", "t3", sessionId = "sess-1")))
            repository.selectSession("sess-1")

            // A reaction in the archived thread is refused: a closed session takes no turns.
            assertNull(repository.react(3, Reactions.GOOD_BOT))

            // A plain send still targets the active session, never the archived one.
            val key = repository.send("hi")!!
            assertEquals("sess-2", dao.pendingTurn(key)?.sessionId)
        }

    @Test
    fun `a question stuck in sending is freed by the next sync`() =
        runBlocking {
            val answers = mutableListOf<String>()
            val repository = seededRepository(configuredSettings(), answeringHost(answers))
            repository.sync()
            dao.setQuestionAnswer("msg-1", "talk-1", AnswerState.SENDING.name)

            assertTrue(repository.sync())

            val question = repository.items.first()[1].question!!
            assertEquals(AnswerState.FAILED, question.answerState)
        }
}
