package com.winlite

import android.app.Application
import com.winlite.inputcontrols.ExternalController
import com.winlite.ui.UiStrings
import com.winlite.ui.toast.ForegroundActivityTracker

class WinLiteApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ExternalController.initializeDevicePreferences(this)
        UiStrings.install(this)
        ForegroundActivityTracker.install(this)
    }
}
