package com.macjuu.nanoclawtalk.settings

import com.macjuu.nanoclawtalk.data.ApiOutcome
import com.macjuu.nanoclawtalk.data.MobileApi
import com.macjuu.nanoclawtalk.voice.TtsProbe
import com.macjuu.nanoclawtalk.voice.TtsStatus
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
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
class SettingsViewModelTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        scope.cancel()
        Dispatchers.resetMain()
    }

    private fun viewModel(
        api: MobileApi =
            mockMobileApi {
                respond(
                    content = """{"events":[],"next_cursor":0}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        ntfyApi: NtfyApi =
            mockNtfyApi {
                respond(
                    content = """{"id":"x"}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        ttsProbe: TtsProbe = fakeTtsProbe(),
        repository: SettingsRepository? = null,
    ): SettingsViewModel {
        val repo =
            repository
                ?: testSettingsRepository(
                    File(tempFolder.root, "settings-${UUID.randomUUID()}.preferences_pb"),
                    scope,
                )
        return SettingsViewModel(repo, api, ntfyApi, ttsProbe)
    }

    @Test
    fun `a cleartext url is rejected before anything is stored`() =
        runBlocking {
            val model = viewModel()
            model.onServerUrlChange("http://office-pc.tail8ccade.ts.net")
            model.save()

            val state = withTimeout(10_000) { model.state.first { it.error != null } }
            assertEquals(SettingsError.CLEARTEXT_URL, state.error)
            assertFalse(state.saved)
        }

    @Test
    fun `a valid url and token save and clear the token field`() =
        runBlocking {
            val model = viewModel()
            model.onServerUrlChange(" https://office-pc.tail8ccade.ts.net/nanoclaw/ ")
            model.onTokenChange("secret-token")
            model.save()

            val state = withTimeout(10_000) { model.state.first { it.saved } }
            assertNull(state.error)
            assertEquals("https://office-pc.tail8ccade.ts.net/nanoclaw", state.serverUrl)
            assertEquals("", state.tokenInput)
            assertTrue(state.hasToken)
        }

    @Test
    fun `token visibility toggles and resets on change`() {
        val model = viewModel()
        assertFalse(model.state.value.tokenVisible)
        model.toggleTokenVisibility()
        assertTrue(model.state.value.tokenVisible)
        model.toggleTokenVisibility()
        assertFalse(model.state.value.tokenVisible)
    }

    @Test
    fun `test connection reports ok when the events endpoint answers 200`() =
        runBlocking {
            var path = ""
            var auth = ""
            val model =
                viewModel(
                    mockMobileApi { request ->
                        path = request.url.encodedPath
                        auth = request.headers[HttpHeaders.Authorization] ?: ""
                        respond(
                            content = """{"events":[],"next_cursor":0}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    },
                )
            model.onServerUrlChange("https://office-pc.tail8ccade.ts.net/nanoclaw")
            model.onTokenChange("secret-token")
            model.testConnection()

            val state = withTimeout(10_000) { model.state.first { it.testResult != null } }
            assertEquals(ConnectionTestResult.OK, state.testResult)
            assertFalse(state.testing)
            assertEquals("/nanoclaw/webhook/mobile/events", path)
            assertEquals("Bearer secret-token", auth)
        }

    @Test
    fun `test connection reports unauthorized and unreachable outcomes`() =
        runBlocking {
            val unauthorized =
                viewModel(
                    mockMobileApi {
                        respond(
                            content = """{"error":"unauthorized"}""",
                            status = HttpStatusCode.Unauthorized,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    },
                )
            unauthorized.onServerUrlChange("https://host.test")
            unauthorized.onTokenChange("bad-token")
            unauthorized.testConnection()
            assertEquals(
                ConnectionTestResult.UNAUTHORIZED,
                withTimeout(10_000) { unauthorized.state.first { it.testResult != null } }.testResult,
            )

            val unreachable =
                viewModel(
                    mockMobileApi {
                        respond(
                            content = "boom",
                            status = HttpStatusCode.InternalServerError,
                            headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                        )
                    },
                )
            unreachable.onServerUrlChange("https://host.test")
            unreachable.onTokenChange("token")
            unreachable.testConnection()
            assertEquals(
                ConnectionTestResult.UNREACHABLE,
                withTimeout(10_000) { unreachable.state.first { it.testResult != null } }.testResult,
            )
        }

    @Test
    fun `test connection needs a valid url and a token`() =
        runBlocking {
            val model = viewModel()
            model.onServerUrlChange("not a url")
            model.testConnection()
            assertEquals(
                ConnectionTestResult.SETUP,
                withTimeout(10_000) { model.state.first { it.testResult != null } }.testResult,
            )

            val noToken = viewModel()
            noToken.onServerUrlChange("https://host.test")
            noToken.testConnection()
            assertEquals(
                ConnectionTestResult.SETUP,
                withTimeout(10_000) { noToken.state.first { it.testResult != null } }.testResult,
            )
        }

    @Test
    fun `selecting public mode saves and tests the public url`() =
        runBlocking {
            var path = ""
            val repo =
                testSettingsRepository(
                    File(tempFolder.root, "settings-${UUID.randomUUID()}.preferences_pb"),
                    scope,
                )
            val model =
                viewModel(
                    repository = repo,
                    api =
                        mockMobileApi { request ->
                            path = request.url.encodedPath
                            respond(
                                content = """{"events":[],"next_cursor":0}""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        },
                )
            model.onServerUrlChange("https://host.example.ts.net/nanoclaw")
            model.onPublicUrlChange(" https://host.example.com ")
            model.onConnectionModeChange(ConnectionMode.PUBLIC)
            model.onTokenChange("secret-token")
            model.save()

            withTimeout(10_000) { model.state.first { it.saved } }
            val stored = repo.settings.first()
            assertEquals(ConnectionMode.PUBLIC, stored.connectionMode)
            assertEquals("https://host.example.ts.net/nanoclaw", stored.serverBaseUrl)
            assertEquals("https://host.example.com", stored.publicBaseUrl)
            assertEquals("https://host.example.com", stored.activeBaseUrl)

            model.testConnection()
            val state = withTimeout(10_000) { model.state.first { it.testResult != null } }
            assertEquals(ConnectionTestResult.OK, state.testResult)
            assertEquals("/webhook/mobile/events", path)
        }

    @Test
    fun `public mode requires a valid public url`() =
        runBlocking<Unit> {
            val model = viewModel()
            model.onServerUrlChange("https://host.example.ts.net")
            model.onConnectionModeChange(ConnectionMode.PUBLIC)
            model.save()
            assertEquals(SettingsError.EMPTY_URL, model.state.value.error)

            model.onPublicUrlChange("http://host.example.com")
            model.save()
            assertEquals(SettingsError.CLEARTEXT_URL, model.state.value.error)
            assertFalse(model.state.value.saved)
        }

    @Test
    fun `an invalid unused url does not block saving the selected method`() =
        runBlocking {
            val repo =
                testSettingsRepository(
                    File(tempFolder.root, "settings-${UUID.randomUUID()}.preferences_pb"),
                    scope,
                )
            repo.save(
                serverBaseUrl = "https://host.example.ts.net/nanoclaw",
                token = "secret-token",
                publicBaseUrl = "https://host.example.com",
                connectionMode = ConnectionMode.TAILSCALE,
            )
            val model = viewModel(repository = repo)
            withTimeout(10_000) { model.state.first { it.serverUrl == "https://host.example.ts.net/nanoclaw" } }

            // Half-typed public URL, then save the valid Tailscale method: the stored public URL
            // must be kept, not overwritten with the invalid text, and the save must succeed.
            model.onConnectionModeChange(ConnectionMode.PUBLIC)
            model.onPublicUrlChange("http://not-https.example.com")
            model.onConnectionModeChange(ConnectionMode.TAILSCALE)
            model.onServerUrlChange("https://host.example.ts.net/nanoclaw")
            model.save()

            withTimeout(10_000) { model.state.first { it.saved } }
            val stored = repo.settings.first()
            assertEquals("https://host.example.com", stored.publicBaseUrl)
            assertEquals("https://host.example.ts.net/nanoclaw", stored.serverBaseUrl)
            assertEquals(ConnectionMode.TAILSCALE, stored.connectionMode)
        }

    @Test
    fun `the stored token is reused for the saved public url`() =
        runBlocking {
            val repo =
                testSettingsRepository(
                    File(tempFolder.root, "settings-${UUID.randomUUID()}.preferences_pb"),
                    scope,
                )
            repo.save(
                serverBaseUrl = "https://host.example.ts.net/nanoclaw",
                token = "secret-token",
                publicBaseUrl = "https://host.example.com",
                connectionMode = ConnectionMode.TAILSCALE,
            )
            val model = viewModel(repository = repo)
            withTimeout(10_000) { model.state.first { it.serverUrl == "https://host.example.ts.net/nanoclaw" } }

            model.onConnectionModeChange(ConnectionMode.PUBLIC)
            model.testConnection()
            assertEquals(
                ConnectionTestResult.OK,
                withTimeout(10_000) { model.state.first { it.testResult != null } }.testResult,
            )
        }

    @Test
    fun `the stored token is only used for the saved host`() =
        runBlocking {
            var calls = 0
            val api =
                mockMobileApi { request ->
                    if (request.url.encodedPath.endsWith("/events")) calls++
                    respond(
                        content = """{"events":[],"next_cursor":0}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            val model = viewModel(api)
            model.onServerUrlChange("https://host.test")
            model.onTokenChange("secret-token")
            model.save()
            withTimeout(10_000) { model.state.first { it.saved } }

            // Same URL, blank field: the stored token is used.
            model.onServerUrlChange("https://host.test")
            model.testConnection()
            assertEquals(
                ConnectionTestResult.OK,
                withTimeout(10_000) { model.state.first { it.testResult != null } }.testResult,
            )
            assertEquals(1, calls)

            // A different URL with a blank field must not receive the stored token.
            model.onServerUrlChange("https://evil.test")
            model.testConnection()
            assertEquals(
                ConnectionTestResult.SETUP,
                withTimeout(10_000) { model.state.first { it.testResult != null } }.testResult,
            )
            assertEquals(1, calls)
        }

    @Test
    fun `leaving the screen hides a revealed token`() {
        val model = viewModel()
        model.toggleTokenVisibility()
        assertTrue(model.state.value.tokenVisible)
        model.hideToken()
        assertFalse(model.state.value.tokenVisible)
    }

    @Test
    fun `changing the url or token clears a previous test result`() =
        runBlocking {
            val model = viewModel()
            model.onServerUrlChange("https://host.test")
            model.onTokenChange("token")
            model.testConnection()
            withTimeout(10_000) { model.state.first { it.testResult != null } }

            model.onServerUrlChange("https://host2.test")
            assertNull(model.state.value.testResult)
        }

    @Test
    fun `stored ntfy secrets are only reused for the stored server`() =
        runBlocking {
            val file = File(tempFolder.root, "settings-${UUID.randomUUID()}.preferences_pb")
            val repo = testSettingsRepository(file, scope)
            repo.saveNtfy("https://ntfy.example.com", "nanoclaw-topic", "user", "stored-pass", null)
            val auths = mutableListOf<String?>()
            val model =
                viewModel(
                    repository = repo,
                    ntfyApi =
                        mockNtfyApi { request ->
                            auths += request.headers["Authorization"]
                            respond(
                                content = """{"id":"x"}""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        },
                )
            withTimeout(10_000) { model.state.first { it.ntfy.topic == "nanoclaw-topic" } }

            // Same server with blank fields: the stored username+password become Basic auth.
            model.testNotification()
            withTimeout(10_000) { model.state.first { it.ntfy.testResult == NtfyTestResult.SENT } }
            assertTrue(auths.last()?.startsWith("Basic ") == true)

            // A different server with blank credential fields must not receive stored secrets.
            model.onNtfyServerUrlChange("https://other.example.com")
            model.testNotification()
            withTimeout(10_000) { model.state.first { it.ntfy.testResult == NtfyTestResult.SENT && !it.ntfy.testing } }
            assertEquals(null, auths.last())
        }

    @Test
    fun `clearing a field is not overwritten by a later settings emission`() =
        runBlocking {
            val file = File(tempFolder.root, "settings-${UUID.randomUUID()}.preferences_pb")
            val repo = testSettingsRepository(file, scope)
            repo.save("https://host.test", "tok", "", ConnectionMode.TAILSCALE)
            val model = viewModel(repository = repo)
            withTimeout(10_000) { model.state.first { it.serverUrl == "https://host.test" } }

            model.onServerUrlChange("")
            // Any later DataStore emission (e.g. a theme change) must leave the cleared field empty.
            repo.setThemeMode(ThemeMode.DARK)
            withTimeout(10_000) { model.state.first { it.themeMode == ThemeMode.DARK } }
            assertEquals("", model.state.value.serverUrl)
        }

    @Test
    fun `notification fields are prefilled from the host config without touching stored local values`() =
        runBlocking {
            fun hostApi() =
                mockMobileApi { request ->
                    if (request.url.encodedPath.endsWith("/notifications")) {
                        respond(
                            content =
                                """{"ntfy":{"server":"https://ntfy.host.test","topic":"host-topic",
                                   "token":"tk_host_write","username":"host-user"}}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    } else {
                        respond(
                            content = """{"events":[],"next_cursor":0}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                }

            val file = File(tempFolder.root, "settings-${UUID.randomUUID()}.preferences_pb")
            val repo = testSettingsRepository(file, scope)
            repo.save("https://host.test", "host-token", "", ConnectionMode.TAILSCALE)
            val model = viewModel(api = hostApi(), repository = repo)

            val state = withTimeout(10_000) { model.state.first { it.ntfy.topic == "host-topic" } }
            assertEquals("https://ntfy.host.test", state.ntfy.serverUrl)
            assertEquals("host-user", state.ntfy.username)
            assertEquals("tk_host_write", state.ntfy.tokenInput)
            assertTrue(state.ntfy.tokenFromHost)
            assertFalse(state.ntfy.hasToken)

            // An unrelated settings write (e.g. changing the TTS engine) triggers a fresh
            // DataStore emission; the host-prefilled ntfy fields must survive it.
            model.setTtsEngine("com.google.android.tts")
            withTimeout(10_000) { model.state.first { it.ttsEngine == "com.google.android.tts" } }
            assertEquals("https://ntfy.host.test", model.state.value.ntfy.serverUrl)
            assertEquals("host-topic", model.state.value.ntfy.topic)
            assertEquals("host-user", model.state.value.ntfy.username)
            assertEquals("tk_host_write", model.state.value.ntfy.tokenInput)
            assertTrue(model.state.value.ntfy.tokenFromHost)

            // Typing a token clears the from-host hint; saving stores it.
            model.onNtfyTokenChange("tk_mine")
            assertFalse(model.state.value.ntfy.tokenFromHost)

            // Local stored ntfy values are never overwritten by the host config.
            val other = File(tempFolder.root, "settings-${UUID.randomUUID()}.preferences_pb")
            val otherRepo = testSettingsRepository(other, scope)
            otherRepo.save("https://host.test", "host-token", "", ConnectionMode.TAILSCALE)
            otherRepo.saveNtfy("https://ntfy.local.test", "local-topic", "local-user", null, "tk_local")
            val second = viewModel(api = hostApi(), repository = otherRepo)
            withTimeout(10_000) { second.state.first { it.ntfy.topic == "local-topic" } }
            // Give the host fetch a chance to (not) overwrite.
            assertEquals("https://ntfy.local.test", second.state.value.ntfy.serverUrl)
            assertEquals("local-user", second.state.value.ntfy.username)
            assertFalse(second.state.value.ntfy.tokenFromHost)
        }

    @Test
    fun `a user-touched token is not refilled by the host config when cleared`() =
        runBlocking {
            val gate = CompletableDeferred<Unit>()
            val api =
                mockMobileApi { request ->
                    if (request.url.encodedPath.endsWith("/notifications")) {
                        gate.await()
                        respond(
                            content =
                                """{"ntfy":{"server":"https://ntfy.host.test","topic":"host-topic","token":"tk_host_write"}}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    } else {
                        respond(
                            content = """{"events":[],"next_cursor":0}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                }
            val file = File(tempFolder.root, "settings-${UUID.randomUUID()}.preferences_pb")
            val repo = testSettingsRepository(file, scope)
            repo.save("https://host.test", "host-token", "", ConnectionMode.TAILSCALE)
            val model = viewModel(api = api, repository = repo)
            withTimeout(10_000) { model.state.first { it.serverUrl == "https://host.test" } }

            // The user types a token and clears it again before the host fetch returns.
            model.onNtfyTokenChange("tk_mine")
            model.onNtfyTokenChange("")
            gate.complete(Unit)
            val state = withTimeout(10_000) { model.state.first { it.ntfy.topic == "host-topic" } }

            assertEquals("", state.ntfy.tokenInput)
            assertFalse(state.ntfy.tokenFromHost)
        }

    @Test
    fun `the tts probe result is exposed for the voice card`() =
        runBlocking {
            val model =
                viewModel(
                    ttsProbe = fakeTtsProbe(TtsStatus(available = false)),
                )
            val state = withTimeout(10_000) { model.state.first { it.ttsStatus != null } }
            assertEquals(false, state.ttsStatus?.available)
        }

    @Test
    fun `tts engines are listed and choosing one persists and re-probes that engine`() =
        runBlocking {
            val probe = FakeTtsProbe()
            val repo =
                testSettingsRepository(File(tempFolder.root, "settings-${UUID.randomUUID()}.preferences_pb"), scope)
            val model = viewModel(repository = repo, ttsProbe = probe)

            val initial =
                withTimeout(10_000) {
                    model.state.first {
                        it.ttsEngines.isNotEmpty() &&
                            it.ttsStatus?.available == true
                    }
                }
            assertEquals(listOf("com.samsung.SMT", "com.google.android.tts"), initial.ttsEngines.map { it.packageName })
            assertEquals("Samsung text-to-speech engine", initial.ttsStatus?.engine)
            assertNull(initial.ttsEngine)

            model.setTtsEngine("com.google.android.tts")
            val chosen =
                withTimeout(10_000) {
                    model.state.first {
                        it.ttsEngine == "com.google.android.tts" &&
                            it.ttsStatus?.enginePackage == "com.google.android.tts"
                    }
                }
            assertEquals("Speech Recognition and Synthesis from Google", chosen.ttsStatus?.engine)
            assertEquals("com.google.android.tts", repo.ttsEngineOnce())

            model.setTtsEngine(null)
            withTimeout(10_000) { model.state.first { it.ttsEngine == null } }
            withTimeout(10_000) { repo.ttsEngine.first { it == null } }
            assertTrue(probe.probed.contains(null))
            assertTrue(probe.probed.contains("com.google.android.tts"))
        }

    @Test
    fun `theme mode speech rate and speak policy persist`() =
        runBlocking {
            val repo =
                testSettingsRepository(File(tempFolder.root, "settings-${UUID.randomUUID()}.preferences_pb"), scope)
            val model = viewModel(repository = repo)

            model.setThemeMode(ThemeMode.DARK)
            model.setSpeechRate(1.25f)
            model.setSpeakPolicy(SpeakPolicy.ALWAYS)

            withTimeout(10_000) { repo.themeMode.first { it == ThemeMode.DARK } }
            withTimeout(10_000) { repo.speechRate.first { it == 1.25f } }
            withTimeout(10_000) { repo.speakPolicy.first { it == SpeakPolicy.ALWAYS } }
            val state = model.state.value
            assertEquals(ThemeMode.DARK, state.themeMode)
            assertEquals(1.25f, state.speechRate)
            assertEquals(SpeakPolicy.ALWAYS, state.speakPolicy)

            // Clamped to the slider range.
            model.setSpeechRate(9f)
            assertEquals(SettingsRepository.SPEECH_RATE_MAX, model.state.value.speechRate)
        }

    @Test
    fun `notification settings validate server and topic before saving or testing`() =
        runBlocking {
            val model = viewModel()
            model.onNtfyServerUrlChange("http://ntfy.example.com")
            model.onNtfyTopicChange("topic")
            model.saveNotifications()
            assertEquals(NtfyError.INVALID_SERVER, model.state.value.ntfy.error)

            model.onNtfyServerUrlChange("https://ntfy.example.com")
            model.onNtfyTopicChange("bad topic!")
            model.testNotification()
            assertEquals(NtfyError.INVALID_TOPIC, model.state.value.ntfy.error)
            assertEquals(NtfyTestResult.SETUP, model.state.value.ntfy.testResult)
        }

    @Test
    fun `saving notification settings seals the secrets and clears the inputs`() =
        runBlocking<Unit> {
            val file = File(tempFolder.root, "settings-${UUID.randomUUID()}.preferences_pb")
            val repo = testSettingsRepository(file, scope)
            val model = viewModel(repository = repo)
            model.onNtfyServerUrlChange(" https://ntfy.example.com/ ")
            model.onNtfyTopicChange(" nanoclaw-topic ")
            model.onNtfyUsernameChange("user")
            model.onNtfyPasswordChange("ntfy-pass")
            model.onNtfyTokenChange("tk_token")
            model.saveNotifications()

            val state = withTimeout(10_000) { model.state.first { it.ntfy.saved } }.ntfy
            assertEquals("https://ntfy.example.com", state.serverUrl)
            assertEquals("nanoclaw-topic", state.topic)
            assertEquals("", state.passwordInput)
            assertEquals("", state.tokenInput)
            assertTrue(state.hasPassword)
            assertTrue(state.hasToken)
            val stored = String(file.readBytes(), Charsets.ISO_8859_1)
            assertFalse(stored.contains("ntfy-pass"))
            assertFalse(stored.contains("tk_token"))

            // Clearing the stored token and password updates the flags.
            model.clearNtfyToken()
            model.clearNtfyPassword()
            val cleared = withTimeout(10_000) { model.state.first { !it.ntfy.hasToken && !it.ntfy.hasPassword } }
            // Clearing a secret must not look like "saved" (which navigates away).
            assertFalse(cleared.ntfy.saved)
        }

    @Test
    fun `testing the notification maps the publish outcome and uses stored secrets when fields are blank`() =
        runBlocking {
            val file = File(tempFolder.root, "settings-${UUID.randomUUID()}.preferences_pb")
            val repo = testSettingsRepository(file, scope)
            repo.saveNtfy("https://ntfy.example.com", "nanoclaw-topic", "user", "stored-pass", null)
            var auth = ""
            var body = ""
            val model =
                viewModel(
                    repository = repo,
                    ntfyApi =
                        mockNtfyApi { request ->
                            auth = request.headers["Authorization"] ?: ""
                            body = (request.body as io.ktor.http.content.TextContent).text
                            respond(
                                content = """{"id":"x"}""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        },
                )
            // Flows seed the fields from stored settings; wait for that.
            withTimeout(10_000) { model.state.first { it.ntfy.topic == "nanoclaw-topic" } }
            model.testNotification()

            val state = withTimeout(10_000) { model.state.first { it.ntfy.testResult != null } }
            assertEquals(NtfyTestResult.SENT, state.ntfy.testResult)

            val unauthorized =
                viewModel(
                    repository = repo,
                    ntfyApi =
                        mockNtfyApi {
                            respond(
                                content = """{"error":"unauthorized"}""",
                                status = HttpStatusCode.Unauthorized,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        },
                )
            withTimeout(10_000) { unauthorized.state.first { it.ntfy.topic == "nanoclaw-topic" } }
            unauthorized.testNotification()
            assertEquals(
                NtfyTestResult.UNAUTHORIZED,
                withTimeout(10_000) { unauthorized.state.first { it.ntfy.testResult != null } }.ntfy.testResult,
            )
        }
}
