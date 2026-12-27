package com.macjuu.nanoclawtalk.push

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PushEndpointValidationTest {
    @Test
    fun `accepts an https distributor endpoint`() {
        assertTrue(isAcceptablePushEndpoint("https://ntfy.macjuu.com/upAbCdEfGhIjKl?up=1"))
        assertTrue(isAcceptablePushEndpoint("https://ntfy.macjuu.com:443/upAbCdEfGhIjKl?up=1"))
    }

    @Test
    fun `rejects non-https, credentialed, hostless, odd-port and oversized endpoints`() {
        assertFalse(isAcceptablePushEndpoint("http://ntfy.macjuu.com/upAbCdEfGhIjKl?up=1"))
        assertFalse(isAcceptablePushEndpoint("https://user:pass@ntfy.macjuu.com/upAbCdEfGhIjKl"))
        assertFalse(isAcceptablePushEndpoint("https:///upAbCdEfGhIjKl"))
        assertFalse(isAcceptablePushEndpoint("https://ntfy.macjuu.com:8443/upAbCdEfGhIjKl"))
        assertFalse(isAcceptablePushEndpoint("/relative"))
        assertFalse(isAcceptablePushEndpoint("https://ntfy.macjuu.com/not-a-topic"))
        assertFalse(isAcceptablePushEndpoint(""))
        assertFalse(isAcceptablePushEndpoint("https://ntfy.macjuu.com/" + "u".repeat(3000)))
    }
}
