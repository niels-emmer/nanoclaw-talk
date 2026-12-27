package com.macjuu.nanoclawtalk.settings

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

    private fun viewModel(): SettingsViewModel {
        val file = File(tempFolder.root, "settings-${UUID.randomUUID()}.preferences_pb")
        return SettingsViewModel(testSettingsRepository(file, scope))
    }

    @Test
    fun `a cleartext url is rejected before anything is stored`() =
        runBlocking {
            val model = viewModel()
            model.onServerUrlChange("http://office-pc.tail8ccade.ts.net")
            model.save()

            val state = withTimeout(2_000) { model.state.first { it.error != null } }
            assertEquals(SettingsError.CLEARTEXT_URL, state.error)
            assertTrue(!state.saved)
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
}
