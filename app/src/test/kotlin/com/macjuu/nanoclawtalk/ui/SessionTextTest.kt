package com.macjuu.nanoclawtalk.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneOffset
import java.util.Locale

class SessionTextTest {
    @Test
    fun `a session label is its creation in the local zone, uppercase mono style`() {
        assertEquals("27 DEC 2026 · 09:00", sessionLabel("2026-12-27T09:00:00Z", ZoneOffset.UTC, Locale.US))
        assertEquals("27 DEC 2026 · 11:00", sessionLabel("2026-12-27T09:00:00Z", ZoneOffset.ofHours(2), Locale.US))
        assertEquals("27 DEC 2026 · 09:00", sessionLabel("2026-12-27 09:00:00", ZoneOffset.UTC, Locale.US))
    }

    @Test
    fun `an unparseable creation time is shown as it came`() {
        assertEquals("not-a-date", sessionLabel("not-a-date", ZoneOffset.UTC, Locale.US))
    }
}
