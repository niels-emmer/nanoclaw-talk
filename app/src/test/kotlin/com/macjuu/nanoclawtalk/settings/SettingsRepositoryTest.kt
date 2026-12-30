package com.macjuu.nanoclawtalk.settings

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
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
class SettingsRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun newFile(): File = File(tempFolder.root, "settings-${UUID.randomUUID()}.preferences_pb")

    @Test
    fun `stores the token encrypted and reads it back`() =
        runTest {
            val file = newFile()
            val repository = testSettingsRepository(file, scope)
            repository.save("https://host.example.ts.net", "super-secret-token", "", ConnectionMode.TAILSCALE)

            assertEquals("super-secret-token", repository.token())
            assertTrue(repository.settings.first().hasToken)
            val stored = String(file.readBytes(), Charsets.ISO_8859_1)
            assertFalse(stored.contains("super-secret-token"))
        }

    @Test
    fun `connection mode selects the active base url and defaults to tailscale`() =
        runTest {
            val repository = testSettingsRepository(newFile(), scope)
            assertEquals(ConnectionMode.TAILSCALE, repository.settings.first().connectionMode)
            assertEquals("", repository.settings.first().activeBaseUrl)

            repository.save(
                serverBaseUrl = "https://host.tailnet.ts.net/nanoclaw",
                token = "tok",
                publicBaseUrl = "https://host.example.com",
                connectionMode = ConnectionMode.TAILSCALE,
            )
            assertEquals("https://host.tailnet.ts.net/nanoclaw", repository.settings.first().activeBaseUrl)

            repository.save(
                serverBaseUrl = "https://host.tailnet.ts.net/nanoclaw",
                token = null,
                publicBaseUrl = "https://host.example.com",
                connectionMode = ConnectionMode.PUBLIC,
            )
            val stored = repository.settings.first()
            assertEquals("https://host.example.com", stored.activeBaseUrl)
            assertEquals("https://host.tailnet.ts.net/nanoclaw", stored.serverBaseUrl)
            assertEquals("tok", repository.token())
        }

    @Test
    fun `public mode without a public url reads as setup`() =
        runTest {
            val repository = testSettingsRepository(newFile(), scope)
            repository.save("https://host.example.ts.net", "tok", "", ConnectionMode.PUBLIC)
            val stored = repository.settings.first()
            assertEquals(ConnectionMode.PUBLIC, stored.connectionMode)
            assertEquals("", stored.activeBaseUrl)
            assertEquals("https://host.example.ts.net", stored.serverBaseUrl)
        }

    @Test
    fun `a blank token leaves the stored token alone`() =
        runTest {
            val repository = testSettingsRepository(newFile(), scope)
            repository.save("https://host.example.ts.net", "first-token", "", ConnectionMode.TAILSCALE)
            repository.save("https://other.example.ts.net", "   ", "", ConnectionMode.TAILSCALE)

            assertEquals("first-token", repository.token())
            assertEquals("https://other.example.ts.net", repository.settings.first().serverBaseUrl)
        }

    @Test
    fun `missing data yields empty settings without a token`() =
        runTest {
            val repository = testSettingsRepository(newFile(), scope)
            assertEquals(HostSettings(serverBaseUrl = "", hasToken = false), repository.settings.first())
            assertNull(repository.token())
        }

    @Test
    fun `an unreadable ciphertext yields no token instead of failing`() =
        runTest {
            val repository = testSettingsRepository(newFile(), scope, cipher = FixedCipher("not-a-real-ciphertext"))
            repository.save("https://host.example.ts.net", "token", "", ConnectionMode.TAILSCALE)
            assertTrue(repository.settings.first().hasToken)
            assertNull(repository.token())
        }

    /** Encrypts to a constant the fake decryptor cannot open. */
    private class FixedCipher(
        private val stored: String,
    ) : CredentialCipher {
        override fun encrypt(plain: String): String = stored

        override fun decrypt(encoded: String): String? = null
    }

    @Test
    fun `appearance and voice preferences round-trip with sensible defaults`() =
        runTest {
            val repository = testSettingsRepository(newFile(), scope)
            assertEquals(ThemeMode.SYSTEM, repository.themeMode.first())
            assertEquals(SettingsRepository.DEFAULT_SPEECH_RATE, repository.speechRate.first())
            assertEquals(SpeakPolicy.NOT_SILENT, repository.speakPolicy.first())

            repository.setThemeMode(ThemeMode.LIGHT)
            repository.setSpeechRate(1.3f)
            repository.setSpeakPolicy(SpeakPolicy.NEVER)

            assertEquals(ThemeMode.LIGHT, repository.themeMode.first())
            assertEquals(1.3f, repository.speechRate.first())
            assertEquals(SpeakPolicy.NEVER, repository.speakPolicy.first())
            assertEquals(SpeakPolicy.NEVER, repository.speakPolicyOnce())

            repository.setSpeechRate(5f)
            assertEquals(SettingsRepository.SPEECH_RATE_MAX, repository.speechRateOnce())
        }

    @Test
    fun `tts engine preference follows the system default until a package is chosen`() =
        runTest {
            val repository = testSettingsRepository(newFile(), scope)
            assertNull(repository.ttsEngine.first())
            assertNull(repository.ttsEngineOnce())

            repository.setTtsEngine("com.google.android.tts")
            assertEquals("com.google.android.tts", repository.ttsEngine.first())
            assertEquals("com.google.android.tts", repository.ttsEngineOnce())

            repository.setTtsEngine(null)
            assertNull(repository.ttsEngine.first())
            assertNull(repository.ttsEngineOnce())
        }

    @Test
    fun `ntfy settings encrypt the password and token and can be cleared`() =
        runTest {
            val file = newFile()
            val repository = testSettingsRepository(file, scope)
            repository.saveNtfy(
                serverUrl = "https://ntfy.example.com",
                topic = "nanoclaw-topic",
                username = "user",
                password = "ntfy-password",
                token = "tk_secret_token",
            )

            val settings = repository.ntfySettings.first()
            assertEquals("https://ntfy.example.com", settings.serverUrl)
            assertEquals("nanoclaw-topic", settings.topic)
            assertEquals("user", settings.username)
            assertTrue(settings.hasPassword)
            assertTrue(settings.hasToken)
            val stored = String(file.readBytes(), Charsets.ISO_8859_1)
            assertFalse(stored.contains("ntfy-password"))
            assertFalse(stored.contains("tk_secret_token"))

            val credentials = repository.ntfyCredentials()
            assertEquals("ntfy-password", credentials?.password)
            assertEquals("tk_secret_token", credentials?.token)
            assertEquals("user", credentials?.username)

            repository.clearNtfyPassword()
            assertFalse(repository.ntfySettings.first().hasPassword)
            assertNull(repository.ntfyCredentials()?.password)
            repository.clearNtfyToken()
            assertFalse(repository.ntfySettings.first().hasToken)

            // Blank secrets leave stored ones alone; a missing server/topic has no credentials.
            repository.saveNtfy("https://ntfy.example.com", "t2", "", "p2", null)
            assertEquals("p2", repository.ntfyCredentials()?.password)
            val empty = testSettingsRepository(newFile(), scope)
            assertNull(empty.ntfyCredentials())
        }
}
