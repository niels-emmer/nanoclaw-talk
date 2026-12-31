package com.macjuu.nanoclawtalk.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class HostStateTextTest {
    @Test
    fun `the model id drops only a trailing eight-digit date suffix`() {
        assertEquals("claude-sonnet-4-5", shortModelName("claude-sonnet-4-5-20250929"))
        assertEquals("claude-3-5-sonnet", shortModelName("claude-3-5-sonnet-20241022"))
        assertEquals("gpt-5", shortModelName("gpt-5"))
        assertEquals("claude-sonnet-4-5", shortModelName("  claude-sonnet-4-5  "))
    }

    @Test
    fun `activity age picks the unit by elapsed time and clamps the future to now`() {
        val now = Instant.parse("2026-12-31T10:00:00Z")

        assertEquals(ActivityAge.Now, activityAge("2026-12-31T09:59:30Z", now))
        assertEquals(ActivityAge.Now, activityAge("2026-12-31T10:05:00Z", now))
        assertEquals(ActivityAge.Minutes(5), activityAge("2026-12-31T09:55:00Z", now))
        assertEquals(ActivityAge.Hours(2), activityAge("2026-12-31T08:00:00Z", now))
        assertEquals(ActivityAge.Days(3), activityAge("2026-12-28T09:00:00Z", now))
    }

    @Test
    fun `missing or unparseable activity has no age`() {
        val now = Instant.parse("2026-12-31T10:00:00Z")

        assertNull(activityAge(null, now))
        assertNull(activityAge("", now))
        assertNull(activityAge("yesterday", now))
    }
}
