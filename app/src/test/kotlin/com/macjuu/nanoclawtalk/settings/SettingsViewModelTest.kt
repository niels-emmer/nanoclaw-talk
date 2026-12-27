package com.macjuu.nanoclawtalk.settings

import com.macjuu.nanoclawtalk.data.ApiOutcome
import com.macjuu.nanoclawtalk.data.MobileApi
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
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
    ): SettingsViewModel {
        val file = File(tempFolder.root, "settings-${UUID.randomUUID()}.preferences_pb")
        return SettingsViewModel(testSettingsRepository(file, scope), api)
    }

    @Test
    fun `a cleartext url is rejected before anything is stored`() =
        runBlocking {
            val model = viewModel()
            model.onServerUrlChange("http://office-pc.tail8ccade.ts.net")
            model.save()

            val state = withTimeout(2_000) { model.state.first { it.error != null } }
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

            val state = withTimeout(2_000) { model.state.first { it.saved } }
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

            val state = withTimeout(2_000) { model.state.first { it.testResult != null } }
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
                withTimeout(2_000) { unauthorized.state.first { it.testResult != null } }.testResult,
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
                withTimeout(2_000) { unreachable.state.first { it.testResult != null } }.testResult,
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
                withTimeout(2_000) { model.state.first { it.testResult != null } }.testResult,
            )

            val noToken = viewModel()
            noToken.onServerUrlChange("https://host.test")
            noToken.testConnection()
            assertEquals(
                ConnectionTestResult.SETUP,
                withTimeout(2_000) { noToken.state.first { it.testResult != null } }.testResult,
            )
        }

    @Test
    fun `the stored token is only used for the saved host`() =
        runBlocking {
            var calls = 0
            val api =
                mockMobileApi {
                    calls++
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
            withTimeout(2_000) { model.state.first { it.saved } }

            // Same URL, blank field: the stored token is used.
            model.onServerUrlChange("https://host.test")
            model.testConnection()
            assertEquals(
                ConnectionTestResult.OK,
                withTimeout(2_000) { model.state.first { it.testResult != null } }.testResult,
            )
            assertEquals(1, calls)

            // A different URL with a blank field must not receive the stored token.
            model.onServerUrlChange("https://evil.test")
            model.testConnection()
            assertEquals(
                ConnectionTestResult.SETUP,
                withTimeout(2_000) { model.state.first { it.testResult != null } }.testResult,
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
            withTimeout(2_000) { model.state.first { it.testResult != null } }

            model.onServerUrlChange("https://host2.test")
            assertNull(model.state.value.testResult)
        }
}
