package com.macjuu.nanoclawtalk

import android.app.Application
import com.macjuu.nanoclawtalk.diagnostics.CrashRecorder
import dagger.hilt.android.HiltAndroidApp

/** The application, and the root of the Hilt object graph. */
@HiltAndroidApp
class NanoClawTalkApplication : Application() {
    override fun onCreate() {
        // Installed first so a crash during Hilt startup is recorded too; chains to the
        // previous handler, so the process still stops the way Android expects.
        CrashRecorder.install(this)
        super.onCreate()
    }
}
