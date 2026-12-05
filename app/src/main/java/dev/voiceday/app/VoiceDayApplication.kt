package dev.voiceday.app

import android.app.Activity
import android.app.Application
import dev.voiceday.capture.FloatingCaptureHost

class VoiceDayApplication : Application(), FloatingCaptureHost {
    override val captureActivity: Class<out Activity> = CaptureActivity::class.java

    override fun onCreate() {
        super.onCreate()
        // Remove credentials used by the earlier network integrations during upgrade.
        deleteSharedPreferences("openai")
        deleteSharedPreferences("voiceday_server")
    }
}
