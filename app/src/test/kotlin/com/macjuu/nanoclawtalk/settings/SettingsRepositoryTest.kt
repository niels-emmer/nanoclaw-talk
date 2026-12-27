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
            repository.save("https://host.example.ts.net", "super-secret-token")

            assertEquals("super-secret-token", repository.token())
            assertTrue(repository.settings.first().hasToken)
            val stored = String(file.readBytes(), Charsets.ISO_8859_1)
            assertFalse(stored.contains("super-secret-token"))
        }

    @Test
    fun `a blank token leaves the stored token alone`() =
        runTest {
            val repository = testSettingsRepository(newFile(), scope)
            repository.save("https://host.example.ts.net", "first-token")
            repository.save("https://other.example.ts.net", "   ")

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
            repository.save("https://host.example.ts.net", "token")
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
}
