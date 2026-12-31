package com.macjuu.nanoclawtalk.push

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PushStateStoreTest {
    @Test
    fun `the seen marker only moves forward`() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val store = PushStateStore(context)
            val start = store.lastSeenSeqOnce()

            store.markSeenThrough(start + 5)
            assertEquals(start + 5, store.lastSeenSeqOnce())

            // A replay or an older reply never moves the marker back.
            store.markSeenThrough(start + 2)
            assertEquals(start + 5, store.lastSeenSeqOnce())

            store.markSeenThrough(start + 9)
            assertEquals(start + 9, store.lastSeenSeqOnce())
        }
}
