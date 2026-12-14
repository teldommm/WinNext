package com.winlator.cmod

import android.app.Application
import com.winlator.cmod.inputcontrols.ExternalController
import com.winlator.cmod.ui.UiStrings
import com.winlator.cmod.ui.toast.ForegroundActivityTracker

class WinlatorApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ExternalController.initializeDevicePreferences(this)
        UiStrings.install(this)
        ForegroundActivityTracker.install(this)
    }
}
