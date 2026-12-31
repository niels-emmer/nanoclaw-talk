package com.macjuu.nanoclawtalk.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepLinkBusTest {
    @Test
    fun `composer focus and camera requests are one-shot`() {
        val bus = DeepLinkBus()
        assertFalse(bus.composerFocus.value)
        assertFalse(bus.cameraRequest.value)

        bus.requestComposerFocus()
        bus.requestCamera()
        assertTrue(bus.composerFocus.value)
        assertTrue(bus.cameraRequest.value)

        bus.consumeComposerFocus()
        bus.consumeCamera()
        assertFalse(bus.composerFocus.value)
        assertFalse(bus.cameraRequest.value)
    }
}
