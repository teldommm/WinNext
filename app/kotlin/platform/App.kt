package com.winlite.platform

import android.app.Application
import android.content.Intent
import com.winlite.input.gamepad.ExternalController
import com.winlite.platform.services.NotificationHost
import com.winlite.ui.UiStrings
import com.winlite.ui.session.XServerDisplayActivity
import com.winlite.ui.shell.MainActivity
import com.winlite.ui.toast.ForegroundActivityTracker

class WinLiteApp : Application(), NotificationHost {
    override fun openIntent(session: Boolean): Intent = if (session) {
        Intent(this, XServerDisplayActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    } else {
        (packageManager.getLaunchIntentForPackage(packageName) ?: Intent(this, MainActivity::class.java))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    }

    override fun requestSessionQuit(): Boolean = XServerDisplayActivity.requestQuit()


    override fun onCreate() {
        super.onCreate()
        ExternalController.initializeDevicePreferences(this)
        UiStrings.install(this)
        ForegroundActivityTracker.install(this)
    }
}
