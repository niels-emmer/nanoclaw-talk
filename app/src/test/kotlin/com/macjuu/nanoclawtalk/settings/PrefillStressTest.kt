package com.macjuu.nanoclawtalk.settings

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
class PrefillStressTest {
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

    private fun hostApi() =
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

    private fun model(repo: SettingsRepository): SettingsViewModel =
        SettingsViewModel(
            repo,
            hostApi(),
            mockNtfyApi {
                respond(
                    content = """{"id":"x"}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
            fakeTtsProbe(),
        )

    @Test
    fun stress() =
        runBlocking {
            repeat(40) { i ->
                val file = File(tempFolder.root, "settings-${UUID.randomUUID()}.preferences_pb")
                val repo = testSettingsRepository(file, scope)
                repo.save("https://host.test", "host-token", "", ConnectionMode.TAILSCALE)
                val first = model(repo)
                withTimeout(5_000) { first.state.first { it.ntfy.topic == "host-topic" } }
                first.setTtsEngine("com.google.android.tts")
                withTimeout(5_000) { first.state.first { it.ttsEngine == "com.google.android.tts" } }

                val other = File(tempFolder.root, "settings-${UUID.randomUUID()}.preferences_pb")
                val otherRepo = testSettingsRepository(other, scope)
                otherRepo.save("https://host.test", "host-token", "", ConnectionMode.TAILSCALE)
                otherRepo.saveNtfy("https://ntfy.local.test", "local-topic", "local-user", null, "tk_local")
                val second = model(otherRepo)
                withTimeout(5_000) { second.state.first { it.ntfy.topic == "local-topic" } }
                println("iteration $i ok")
            }
        }
}
