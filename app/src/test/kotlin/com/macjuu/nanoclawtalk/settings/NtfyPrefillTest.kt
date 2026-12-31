package com.macjuu.nanoclawtalk.settings

import com.macjuu.nanoclawtalk.data.HostNtfyConfig
import org.junit.Assert.assertEquals
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class NtfyPrefillTest {
    private val storedLocal =
        NtfySettings(
            serverUrl = "https://ntfy.local.test",
            topic = "local-topic",
            username = "local-user",
            hasToken = true,
        )
    private val hostConfig =
        HostNtfyConfig(
            server = "https://ntfy.host.test",
            topic = "host-topic",
            token = "tk_host_write",
            username = "host-user",
        )

    @Test
    fun `host config fills nothing while stored local values exist before the screen is seeded`() {
        // The race: the host fetch finishes before ntfySettings seeds the screen. The screen
        // fields are blank, but the stored values must still win.
        val result =
            applyHostNtfyConfig(
                current = NtfyUiState(),
                stored = storedLocal,
                host = hostConfig,
                touchedServer = false,
                touchedTopic = false,
                touchedUsername = false,
                touchedToken = false,
            )

        assertEquals(NtfyUiState(), result)
    }

    @Test
    fun `host config fills nothing once the stored values are on screen`() {
        val seeded =
            NtfyUiState(
                serverUrl = storedLocal.serverUrl,
                topic = storedLocal.topic,
                username = storedLocal.username,
                hasToken = storedLocal.hasToken,
            )

        val result =
            applyHostNtfyConfig(
                current = seeded,
                stored = storedLocal,
                host = hostConfig,
                touchedServer = false,
                touchedTopic = false,
                touchedUsername = false,
                touchedToken = false,
            )

        assertEquals(seeded, result)
    }

    @Test
    fun `host config fills every blank field when nothing is stored or typed`() {
        val result =
            applyHostNtfyConfig(
                current = NtfyUiState(),
                stored = NtfySettings(),
                host = hostConfig,
                touchedServer = false,
                touchedTopic = false,
                touchedUsername = false,
                touchedToken = false,
            )

        assertEquals("https://ntfy.host.test", result.serverUrl)
        assertEquals("host-topic", result.topic)
        assertEquals("host-user", result.username)
        assertEquals("tk_host_write", result.tokenInput)
        assertEquals(true, result.tokenFromHost)
    }

    @Test
    fun `a field the user touched is never filled`() {
        val typed = NtfyUiState(serverUrl = "https://typed.test")

        val result =
            applyHostNtfyConfig(
                current = typed,
                stored = NtfySettings(),
                host = hostConfig,
                touchedServer = true,
                touchedTopic = false,
                touchedUsername = false,
                touchedToken = false,
            )

        assertEquals("https://typed.test", result.serverUrl)
        assertEquals("host-topic", result.topic)
        assertEquals("host-user", result.username)
    }

    @Test
    fun `a stored token blocks the host token prefill`() {
        val stored = NtfySettings(hasToken = true)

        val result =
            applyHostNtfyConfig(
                current = NtfyUiState(),
                stored = stored,
                host = hostConfig,
                touchedServer = false,
                touchedTopic = false,
                touchedUsername = false,
                touchedToken = false,
            )

        assertEquals("", result.tokenInput)
        assertEquals(false, result.tokenFromHost)
        assertEquals("host-topic", result.topic)
    }
}
