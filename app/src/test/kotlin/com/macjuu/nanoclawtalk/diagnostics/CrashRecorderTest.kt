package com.macjuu.nanoclawtalk.diagnostics

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CrashRecorderTest {
    @Test
    fun `format includes the version, time, thread and the full causal stack`() {
        val error = IllegalStateException("boom", IllegalArgumentException("cause"))
        val text = CrashRecorder.format(Thread("worker-7"), error, Instant.parse("2026-12-31T04:55:44Z"))

        assertTrue(text.contains("NanoClaw Talk "))
        assertTrue(text.contains("time: 2026-12-31T04:55:44Z"))
        assertTrue(text.contains("thread: worker-7"))
        assertTrue(text.contains("java.lang.IllegalStateException: boom"))
        assertTrue(text.contains("Caused by: java.lang.IllegalArgumentException: cause"))
        assertTrue(text.contains("CrashRecorderTest"))
    }
}
